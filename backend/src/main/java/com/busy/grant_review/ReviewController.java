package com.busy.grant_review;

import java.security.Principal;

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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ReviewController {

    private final JdbcClient jdbc;

    public ReviewController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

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
