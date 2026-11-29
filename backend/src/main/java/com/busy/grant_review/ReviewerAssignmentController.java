package com.busy.grant_review;

import java.security.Principal;
import java.time.LocalDate;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;

@RestController
public class ReviewerAssignmentController {

    private final JdbcClient jdbc;

    public ReviewerAssignmentController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @PostMapping("/api/applications/{id}/assignments")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public CreatedAssignment assign(
            @PathVariable("id") long applicationId,
            @Valid @RequestBody AssignReviewerRequest request,
            Principal principal) {

        String status = jdbc.sql("""
                SELECT status FROM grant_applications
                WHERE id = :applicationId
                FOR UPDATE
                """)
                .param("applicationId", applicationId)
                .query(String.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Application not found."));

        long reviewerId = jdbc.sql("""
                SELECT id FROM users
                WHERE id = :reviewerId AND role = 'REVIEWER' AND enabled = true
                FOR UPDATE
                """)
                .param("reviewerId", request.reviewerId())
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Choose an enabled reviewer."));

        checkEligibility(applicationId, reviewerId);

        long actorId = officerId(principal);

        long assignmentId = jdbc.sql("""
                INSERT INTO reviewer_assignments (
                    application_id, reviewer_id, assigned_by, due_date
                )
                VALUES (:applicationId, :reviewerId, :actorId, :dueDate)
                RETURNING id
                """)
                .param("applicationId", applicationId)
                .param("reviewerId", reviewerId)
                .param("actorId", actorId)
                .param("dueDate", request.dueDate())
                .query(Long.class)
                .single();

        jdbc.sql("""
                INSERT INTO application_events (
                    application_id, actor_id, event_type, event_details
                )
                VALUES (
                    :applicationId, :actorId, 'REVIEWER_ASSIGNED',
                    jsonb_build_object(
                        'assignmentId', CAST(:assignmentId AS bigint),
                        'reviewerId', CAST(:reviewerId AS bigint)
                    )
                )
                """)
                .param("applicationId", applicationId)
                .param("actorId", actorId)
                .param("assignmentId", assignmentId)
                .param("reviewerId", reviewerId)
                .update();

        if ("SUBMITTED".equals(status)) {
            jdbc.sql("""
                    UPDATE grant_applications
                    SET status = 'ASSIGNED', updated_at = CURRENT_TIMESTAMP
                    WHERE id = :applicationId
                    """)
                    .param("applicationId", applicationId)
                    .update();

            jdbc.sql("""
                    INSERT INTO application_events (
                        application_id, actor_id, event_type, old_status, new_status
                    )
                    VALUES (
                        :applicationId, :actorId, 'STATUS_CHANGED',
                        'SUBMITTED', 'ASSIGNED'
                    )
                    """)
                    .param("applicationId", applicationId)
                    .param("actorId", actorId)
                    .update();

            status = "ASSIGNED";
        }

        return new CreatedAssignment(assignmentId, status);
    }

    @PutMapping("/api/applications/{id}/assignments/{assignmentId}/due-date")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void changeDueDate(
            @PathVariable("id") long applicationId,
            @PathVariable("assignmentId") long assignmentId,
            @Valid @RequestBody DueDateRequest request,
            Principal principal) {
        AssignmentState assignment = lockEditableAssignment(applicationId, assignmentId);

        if (assignment.dueDate().equals(request.dueDate())) {
            return;
        }

        jdbc.sql("""
                UPDATE reviewer_assignments
                SET due_date = :dueDate
                WHERE id = :assignmentId
                """)
                .param("dueDate", request.dueDate())
                .param("assignmentId", assignmentId)
                .update();

        recordAssignmentChange(applicationId, assignmentId,
                officerId(principal), "ASSIGNMENT_DUE_DATE_CHANGED", request.dueDate());
    }

    @DeleteMapping("/api/applications/{id}/assignments/{assignmentId}")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void remove(
            @PathVariable("id") long applicationId,
            @PathVariable("assignmentId") long assignmentId,
            Principal principal) {
        AssignmentState assignment = lockEditableAssignment(applicationId, assignmentId);
        long actorId = officerId(principal);

        jdbc.sql("""
                UPDATE reviewer_assignments
                SET removed_at = CURRENT_TIMESTAMP, removed_by = :actorId
                WHERE id = :assignmentId
                """)
                .param("actorId", actorId)
                .param("assignmentId", assignmentId)
                .update();

        recordAssignmentChange(applicationId, assignmentId,
                actorId, "REVIEWER_REMOVED", assignment.dueDate());
    }

    private AssignmentState lockEditableAssignment(long applicationId, long assignmentId) {
        jdbc.sql("""
                SELECT id FROM grant_applications
                WHERE id = :applicationId
                FOR UPDATE
                """)
                .param("applicationId", applicationId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Application not found."));

        AssignmentState assignment = jdbc.sql("""
                SELECT a.due_date,
                       EXISTS (
                           SELECT 1 FROM reviews r
                           WHERE r.assignment_id = a.id AND r.status = 'COMPLETED'
                       ) AS completed
                FROM reviewer_assignments a
                WHERE a.id = :assignmentId
                  AND a.application_id = :applicationId
                  AND a.removed_at IS NULL
                FOR UPDATE OF a
                """)
                .param("applicationId", applicationId)
                .param("assignmentId", assignmentId)
                .query((row, rowNumber) -> new AssignmentState(
                        row.getObject("due_date", LocalDate.class),
                        row.getBoolean("completed")))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Active assignment not found."));

        if (assignment.completed()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "An assignment with a completed review cannot be changed.");
        }

        return assignment;
    }

    private long officerId(Principal principal) {
        return jdbc.sql("SELECT id FROM users WHERE email = :email")
                .param("email", principal.getName())
                .query(Long.class)
                .single();
    }

    private void recordAssignmentChange(
            long applicationId, long assignmentId, long actorId,
            String eventType, LocalDate dueDate) {
        jdbc.sql("""
                INSERT INTO application_events (
                    application_id, actor_id, event_type, event_details
                )
                VALUES (
                    :applicationId, :actorId, :eventType,
                    jsonb_build_object(
                        'assignmentId', CAST(:assignmentId AS bigint),
                        'dueDate', CAST(:dueDate AS date)
                    )
                )
                """)
                .param("applicationId", applicationId)
                .param("assignmentId", assignmentId)
                .param("actorId", actorId)
                .param("eventType", eventType)
                .param("dueDate", dueDate)
                .update();
    }

    public record DueDateRequest(@NotNull LocalDate dueDate) {}

    private record AssignmentState(LocalDate dueDate, boolean completed) {}

    private void checkEligibility(long applicationId, long reviewerId) {
        Eligibility eligibility = jdbc.sql("""
                SELECT
                    EXISTS (
                        SELECT 1 FROM reviewer_conflicts
                        WHERE application_id = :applicationId
                          AND reviewer_id = :reviewerId
                    ) AS has_conflict,
                    EXISTS (
                        SELECT 1 FROM reviewer_assignments
                        WHERE application_id = :applicationId
                          AND reviewer_id = :reviewerId
                          AND removed_at IS NULL
                    ) AS already_assigned,
                    (
                        SELECT COUNT(*)
                        FROM reviewer_assignments assignment
                        WHERE assignment.reviewer_id = :reviewerId
                          AND assignment.removed_at IS NULL
                          AND NOT EXISTS (
                              SELECT 1 FROM reviews review
                              WHERE review.assignment_id = assignment.id
                                AND review.status = 'COMPLETED'
                          )
                    ) AS active_count
                """)
                .param("applicationId", applicationId)
                .param("reviewerId", reviewerId)
                .query((row, rowNumber) -> new Eligibility(
                        row.getBoolean("has_conflict"),
                        row.getBoolean("already_assigned"),
                        row.getLong("active_count")))
                .single();

        if (eligibility.hasConflict()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "This reviewer declared a conflict of interest.");
        }
        if (eligibility.alreadyAssigned()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "This reviewer is already assigned to this application.");
        }
        if (eligibility.activeCount() >= 5) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "This reviewer already has five active assignments.");
        }
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleAssignmentError(
            ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).body(exception.getBody());
    }

    public record AssignReviewerRequest(
            @NotNull @Positive Long reviewerId,
            @NotNull LocalDate dueDate) {}

    public record CreatedAssignment(long assignmentId, String applicationStatus) {}

    private record Eligibility(
            boolean hasConflict, boolean alreadyAssigned, long activeCount) {}
}