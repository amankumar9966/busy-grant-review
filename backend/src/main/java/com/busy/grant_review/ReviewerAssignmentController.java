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

        long actorId = jdbc.sql("SELECT id FROM users WHERE email = :email")
                .param("email", principal.getName())
                .query(Long.class)
                .single();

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