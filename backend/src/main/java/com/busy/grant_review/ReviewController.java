package com.busy.grant_review;

import java.security.Principal;
import java.time.LocalDate;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import jakarta.validation.constraints.NotBlank;

@RestController
public class ReviewController {

    private final JdbcClient jdbc;

    public ReviewController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/applications/{id}/review")
    @PreAuthorize("hasRole('REVIEWER')")
    public MyReview myReview(@PathVariable("id") long applicationId, Principal principal) {
        return jdbc.sql("""
                SELECT a.due_date, COALESCE(r.status, 'PENDING') AS review_status,
                       CAST(r.impact_score AS integer) AS impact_score,
                       CAST(r.feasibility_score AS integer) AS feasibility_score,
                       CAST(r.budget_justification_score AS integer) AS budget_justification_score,
                       r.comments
                FROM reviewer_assignments a
                JOIN users reviewer ON reviewer.id = a.reviewer_id
                LEFT JOIN reviews r ON r.assignment_id = a.id
                WHERE a.application_id = :applicationId
                  AND a.removed_at IS NULL
                  AND reviewer.email = :email
                  AND reviewer.enabled = true
                """)
                .param("applicationId", applicationId)
                .param("email", principal.getName())
                .query((row, rowNumber) -> new MyReview(
                        row.getObject("due_date", LocalDate.class),
                        row.getString("review_status"),
                        row.getObject("impact_score", Integer.class),
                        row.getObject("feasibility_score", Integer.class),
                        row.getObject("budget_justification_score", Integer.class),
                        row.getString("comments")))
                .optional()
                .orElseThrow(this::assignmentNotFound);
    }

    public record MyReview(
            LocalDate dueDate, String status, Integer impactScore,
            Integer feasibilityScore, Integer budgetJustificationScore, String comments) {}

    @PutMapping("/api/applications/{id}/review/draft")
    @PreAuthorize("hasRole('REVIEWER')")
    @Transactional
    public SavedDraft saveDraft(
            @PathVariable("id") long applicationId,
            @Valid @RequestBody DraftRequest request,
            Principal principal) {
        ActiveAssignment assignment = lockActiveAssignment(
                applicationId, principal.getName());

        return jdbc.sql("""
                INSERT INTO reviews (
                    assignment_id, application_id, reviewer_id,
                    impact_score, feasibility_score, budget_justification_score,
                    comments
                )
                VALUES (
                    :assignmentId, :applicationId, :reviewerId,
                    :impact, :feasibility, :budget, :comments
                )
                ON CONFLICT (application_id, reviewer_id) DO UPDATE
                SET assignment_id = EXCLUDED.assignment_id,
                    impact_score = EXCLUDED.impact_score,
                    feasibility_score = EXCLUDED.feasibility_score,
                    budget_justification_score = EXCLUDED.budget_justification_score,
                    comments = EXCLUDED.comments,
                    updated_at = CURRENT_TIMESTAMP
                WHERE reviews.status = 'DRAFT'
                RETURNING id, status
                """)
                .param("assignmentId", assignment.id())
                .param("applicationId", applicationId)
                .param("reviewerId", assignment.reviewerId())
                .param("impact", request.impactScore())
                .param("feasibility", request.feasibilityScore())
                .param("budget", request.budgetJustificationScore())
                .param("comments", request.comments())
                .query((row, rowNumber) -> new SavedDraft(
                        row.getLong("id"), row.getString("status")))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.CONFLICT, "A completed review cannot be edited."));
    }

    @PostMapping("/api/applications/{id}/review/complete")
    @PreAuthorize("hasRole('REVIEWER')")
    @Transactional
    public SavedDraft completeReview(
            @PathVariable("id") long applicationId, Principal principal) {
        ActiveAssignment assignment = lockActiveAssignment(
                applicationId, principal.getName());

        SavedDraft completed = jdbc.sql("""
                UPDATE reviews
                SET status = 'COMPLETED',
                    completed_at = CURRENT_TIMESTAMP,
                    updated_at = CURRENT_TIMESTAMP
                WHERE assignment_id = :assignmentId
                  AND status = 'DRAFT'
                  AND impact_score IS NOT NULL
                  AND feasibility_score IS NOT NULL
                  AND budget_justification_score IS NOT NULL
                  AND comments ~ '[^[:space:]]'
                RETURNING id, status
                """)
                .param("assignmentId", assignment.id())
                .query((row, rowNumber) -> new SavedDraft(
                        row.getLong("id"), row.getString("status")))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Complete an unfinished draft with all three scores and written comments."));

        jdbc.sql("""
                INSERT INTO application_events (
                    application_id, actor_id, event_type
                )
                VALUES (:applicationId, :reviewerId, 'REVIEW_COMPLETED')
                """)
                .param("applicationId", applicationId)
                .param("reviewerId", assignment.reviewerId())
                .update();

        return completed;
    }

    @PostMapping("/api/applications/{id}/review/conflict")
    @PreAuthorize("hasRole('REVIEWER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void declareConflict(
            @PathVariable("id") long applicationId,
            @Valid @RequestBody ConflictRequest request,
            Principal principal) {
        ActiveAssignment assignment = lockActiveAssignment(
                applicationId, principal.getName());

        boolean completed = jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM reviews
                    WHERE assignment_id = :assignmentId
                      AND status = 'COMPLETED'
                )
                """)
                .param("assignmentId", assignment.id())
                .query(Boolean.class)
                .single();

        if (completed) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A conflict cannot withdraw an already completed review.");
        }

        jdbc.sql("""
                INSERT INTO reviewer_conflicts (application_id, reviewer_id, reason)
                VALUES (:applicationId, :reviewerId, :reason)
                """)
                .param("applicationId", applicationId)
                .param("reviewerId", assignment.reviewerId())
                .param("reason", request.reason().trim())
                .update();

        jdbc.sql("""
                UPDATE reviewer_assignments
                SET removed_at = CURRENT_TIMESTAMP, removed_by = :reviewerId
                WHERE id = :assignmentId
                """)
                .param("assignmentId", assignment.id())
                .param("reviewerId", assignment.reviewerId())
                .update();

        jdbc.sql("""
                INSERT INTO application_events (
                    application_id, actor_id, event_type, event_details
                )
                VALUES
                    (:applicationId, :reviewerId, 'CONFLICT_DECLARED',
                     jsonb_build_object('reason', CAST(:reason AS text))),
                    (:applicationId, :reviewerId, 'REVIEWER_REMOVED',
                     jsonb_build_object('assignmentId', CAST(:assignmentId AS bigint)))
                """)
                .param("applicationId", applicationId)
                .param("reviewerId", assignment.reviewerId())
                .param("reason", request.reason().trim())
                .param("assignmentId", assignment.id())
                .update();
    }

    public record ConflictRequest(@NotBlank @Size(max = 1000) String reason) {}

    private ActiveAssignment lockActiveAssignment(long applicationId, String email) {
        jdbc.sql("""
                SELECT id
                FROM grant_applications
                WHERE id = :applicationId
                FOR UPDATE
                """)
                .param("applicationId", applicationId)
                .query(Long.class)
                .optional()
                .orElseThrow(this::assignmentNotFound);

        return jdbc.sql("""
                SELECT assignment.id, assignment.reviewer_id
                FROM reviewer_assignments assignment
                JOIN users reviewer ON reviewer.id = assignment.reviewer_id
                WHERE assignment.application_id = :applicationId
                  AND assignment.removed_at IS NULL
                  AND reviewer.email = :email
                  AND reviewer.enabled = true
                FOR UPDATE OF assignment
                """)
                .param("applicationId", applicationId)
                .param("email", email)
                .query((row, rowNumber) -> new ActiveAssignment(
                        row.getLong("id"), row.getLong("reviewer_id")))
                .optional()
                .orElseThrow(this::assignmentNotFound);
    }

    private ResponseStatusException assignmentNotFound() {
        return new ResponseStatusException(
                HttpStatus.NOT_FOUND, "No active assignment found for this application.");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleReviewError(
            ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).body(exception.getBody());
    }

    public record DraftRequest(
            @Min(1) @Max(5) Integer impactScore,
            @Min(1) @Max(5) Integer feasibilityScore,
            @Min(1) @Max(5) Integer budgetJustificationScore,
            @Size(max = 6000) String comments) {}

    public record SavedDraft(long reviewId, String status) {}

    private record ActiveAssignment(long id, long reviewerId) {}
}
