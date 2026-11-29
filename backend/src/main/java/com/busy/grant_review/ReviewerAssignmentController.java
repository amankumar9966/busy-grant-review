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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import jakarta.validation.constraints.NotEmpty;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;

@RestController
public class ReviewerAssignmentController {

    private final JdbcClient jdbc;
    private final TransactionTemplate assignmentTransactions;

    public ReviewerAssignmentController(
            JdbcClient jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.assignmentTransactions = new TransactionTemplate(transactionManager);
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

    @GetMapping("/api/applications/{id}/assignments")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    public List<AssignmentView> listAssignments(@PathVariable("id") long applicationId) {
        boolean applicationExists = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM grant_applications WHERE id = :applicationId)
                """)
                .param("applicationId", applicationId)
                .query(Boolean.class)
                .single();

        if (!applicationExists) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Application not found.");
        }

        return jdbc.sql("""
                SELECT a.id, a.reviewer_id, reviewer.full_name, a.due_date,
                       COALESCE(r.status, 'PENDING') AS review_status,
                       a.due_date < CURRENT_DATE AND r.status IS DISTINCT FROM 'COMPLETED'
                           AS overdue
                FROM reviewer_assignments a
                JOIN users reviewer ON reviewer.id = a.reviewer_id
                LEFT JOIN reviews r ON r.assignment_id = a.id
                WHERE a.application_id = :applicationId
                  AND a.removed_at IS NULL
                ORDER BY reviewer.full_name, a.id
                """)
                .param("applicationId", applicationId)
                .query((row, rowNumber) -> new AssignmentView(
                        row.getLong("id"),
                        row.getLong("reviewer_id"),
                        row.getString("full_name"),
                        row.getObject("due_date", LocalDate.class),
                        row.getString("review_status"),
                        row.getBoolean("overdue")))
                .list();
    }

    public record AssignmentView(
            long id, long reviewerId, String reviewerName,
            LocalDate dueDate, String reviewStatus, boolean overdue) {}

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

        @GetMapping("/api/reviewers")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    public List<ReviewerOption> listReviewers() {
        return jdbc.sql("""
                SELECT id, full_name
                FROM users
                WHERE role = 'REVIEWER' AND enabled = true
                ORDER BY full_name, id
                """)
                .query((row, rowNumber) -> new ReviewerOption(
                        row.getLong("id"), row.getString("full_name")))
                .list();
    }

    @PostMapping("/api/assignments/bulk")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    public BulkReport assignRound(
            @Valid @RequestBody BulkRequest request, Principal principal) {
        boolean roundExists = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM funding_rounds WHERE id = :roundId)
                """)
                .param("roundId", request.fundingRoundId())
                .query(Boolean.class)
                .single();

        if (!roundExists) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Funding round not found.");
        }

        var reviewerIds = new LinkedHashSet<>(request.reviewerIds());
        List<ReviewerOption> reviewers = jdbc.sql("""
                SELECT id, full_name
                FROM users
                WHERE id IN (:reviewerIds) AND role = 'REVIEWER' AND enabled = true
                ORDER BY id
                """)
                .param("reviewerIds", reviewerIds)
                .query((row, rowNumber) -> new ReviewerOption(
                        row.getLong("id"), row.getString("full_name")))
                .list();

        if (reviewers.size() != reviewerIds.size()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Choose enabled reviewer accounts.");
        }

        List<RoundApplication> applications = jdbc.sql("""
                SELECT id, organization_name
                FROM grant_applications
                WHERE funding_round_id = :roundId
                ORDER BY id
                """)
                .param("roundId", request.fundingRoundId())
                .query((row, rowNumber) -> new RoundApplication(
                        row.getLong("id"), row.getString("organization_name")))
                .list();

        List<BulkEntry> entries = new ArrayList<>();
        for (RoundApplication application : applications) {
            for (ReviewerOption reviewer : reviewers) {
                entries.add(assignPair(application, reviewer, request.dueDate(), principal));
            }
        }

        long succeeded = entries.stream().filter(BulkEntry::succeeded).count();
        return new BulkReport(succeeded, entries.size() - succeeded, entries);
    }

    private BulkEntry assignPair(
            RoundApplication application, ReviewerOption reviewer,
            LocalDate dueDate, Principal principal) {
        boolean succeeded = true;
        String message = "Assigned.";

        try {
            assignmentTransactions.executeWithoutResult(transaction ->
                    assign(application.id(), new AssignReviewerRequest(reviewer.id(), dueDate),
                            principal));
        } catch (AssignmentRefused refusal) {
            if (refusal.reason == RefusalReason.ALREADY_ASSIGNED) {
                message = "Already assigned. Existing due date kept.";
            } else {
                succeeded = false;
                message = refusal.getReason();
            }
        }

        return new BulkEntry(application.id(), application.organizationName(),
                reviewer.id(), reviewer.fullName(), succeeded, message);
    }

    public record ReviewerOption(long id, String fullName) {}

    public record BulkRequest(
            @NotNull @Positive Long fundingRoundId,
            @NotEmpty List<@NotNull @Positive Long> reviewerIds,
            @NotNull LocalDate dueDate) {}

    public record BulkReport(long succeeded, long refused, List<BulkEntry> entries) {}

    public record BulkEntry(
            long applicationId, String organizationName, long reviewerId,
            String reviewerName, boolean succeeded, String message) {}

    private record RoundApplication(long id, String organizationName) {}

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
            throw new AssignmentRefused(
                    RefusalReason.CONFLICT_OF_INTEREST,
                    "This reviewer declared a conflict of interest.");
        }
        if (eligibility.alreadyAssigned()) {
            throw new AssignmentRefused(
                    RefusalReason.ALREADY_ASSIGNED,
                    "This reviewer is already assigned to this application.");
        }
        if (eligibility.activeCount() >= 5) {
            throw new AssignmentRefused(
                    RefusalReason.WORKLOAD_LIMIT,
                    "This reviewer already has five active assignments.");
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

        private enum RefusalReason {
        CONFLICT_OF_INTEREST,
        ALREADY_ASSIGNED,
        WORKLOAD_LIMIT
    }

    private static class AssignmentRefused extends ResponseStatusException {
        private final RefusalReason reason;

        AssignmentRefused(RefusalReason reason, String message) {
            super(HttpStatus.CONFLICT, message);
            this.reason = reason;
        }
    }

    private record Eligibility(
            boolean hasConflict, boolean alreadyAssigned, long activeCount) {}
}
