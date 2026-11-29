package com.busy.grant_review;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.transaction.annotation.Isolation;

@RestController
public class GrantApplicationController {

    private final JdbcClient jdbc;

    public GrantApplicationController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @PostMapping("/api/applications")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public CreatedApplication create(
            @Valid @RequestBody CreateApplicationRequest request,
            Principal principal) {
        CreatedApplication application = jdbc.sql("""
                INSERT INTO grant_applications (
                    organization_name, contact_email, funding_round_id,
                    amount_requested, submission_date, owning_officer_id
                )
                SELECT :organization, :email, fr.id,
                       :amount, :submissionDate, officer.id
                FROM funding_rounds fr
                JOIN users officer
                    ON officer.id = :ownerId
                    AND officer.role = 'PROGRAM_OFFICER'
                    AND officer.enabled = true
                WHERE fr.id = :roundId
                RETURNING id, status
                """)
                .param("organization", request.organizationName().trim())
                .param("email", request.contactEmail().trim())
                .param("amount", request.amountRequested())
                .param("submissionDate", request.submissionDate())
                .param("ownerId", request.owningOfficerId())
                .param("roundId", request.fundingRoundId())
                .query((row, rowNumber) -> new CreatedApplication(
                        row.getLong("id"),
                        row.getString("status")))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Choose an existing funding round and an enabled program officer."));

        int eventsWritten = jdbc.sql("""
                INSERT INTO application_events (
                    application_id, actor_id, event_type, new_status
                )
                SELECT :applicationId, id, 'CREATED', :status
                FROM users
                WHERE email = :actorEmail
                """)
                .param("applicationId", application.id())
                .param("status", application.status())
                .param("actorEmail", principal.getName())
                .update();

        if (eventsWritten != 1) {
            throw new IllegalStateException("Could not record the application creator.");
        }

        return application;
    }

        @PutMapping("/api/applications/{id}")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(
            @PathVariable("id") long id,
            @Valid @RequestBody CreateApplicationRequest request,
            Principal principal) {
        int updated = jdbc.sql("""
                UPDATE grant_applications a
                SET organization_name = :organization,
                    contact_email = :email,
                    funding_round_id = fr.id,
                    amount_requested = :amount,
                    submission_date = :submissionDate,
                    owning_officer_id = officer.id,
                    updated_at = CURRENT_TIMESTAMP
                FROM funding_rounds fr, users officer
                WHERE a.id = :applicationId
                  AND fr.id = :roundId
                  AND officer.id = :ownerId
                  AND officer.role = 'PROGRAM_OFFICER'
                  AND officer.enabled = true
                """)
                .param("applicationId", id)
                .param("organization", request.organizationName().trim())
                .param("email", request.contactEmail().trim())
                .param("amount", request.amountRequested())
                .param("submissionDate", request.submissionDate())
                .param("ownerId", request.owningOfficerId())
                .param("roundId", request.fundingRoundId())
                .update();

        if (updated == 0) {
            getApplication(id, principal);
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Choose an existing funding round and an enabled program officer.");
        }
    }

        @PostMapping("/api/applications/{id}/archive")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(@PathVariable("id") long id, Principal principal) {
        setArchived(id, true, principal);
    }

    @PostMapping("/api/applications/{id}/restore")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restore(@PathVariable("id") long id, Principal principal) {
        setArchived(id, false, principal);
    }

    private void setArchived(long id, boolean archived, Principal principal) {
        int eventsWritten = jdbc.sql("""
                WITH changed AS (
                    UPDATE grant_applications a
                    SET archived = :archived,
                        updated_at = CURRENT_TIMESTAMP
                    FROM users actor
                    WHERE a.id = :applicationId
                      AND a.archived <> :archived
                      AND actor.email = :actorEmail
                      AND actor.role = 'PROGRAM_OFFICER'
                      AND actor.enabled = true
                    RETURNING a.id, actor.id AS actor_id
                )
                INSERT INTO application_events (application_id, actor_id, event_type)
                SELECT id, actor_id, :eventType
                FROM changed
                """)
                .param("applicationId", id)
                .param("archived", archived)
                .param("actorEmail", principal.getName())
                .param("eventType", archived ? "ARCHIVED" : "RESTORED")
                .update();

        if (eventsWritten == 0) {
            getApplication(id, principal);
        }
    }

    @GetMapping("/api/applications/{id}")
    public ApplicationDetail getApplication(
            @PathVariable("id") long id, Principal principal) {
        return jdbc.sql("""
                SELECT a.id, a.organization_name, a.contact_email,
                       fr.id AS round_id, fr.name AS round_name,
                       a.amount_requested, a.submission_date,
                       owner.id AS officer_id, owner.full_name AS officer_name,
                       a.status, a.archived, a.decision, a.decision_notes
                FROM grant_applications a
                JOIN funding_rounds fr ON fr.id = a.funding_round_id
                JOIN users owner ON owner.id = a.owning_officer_id
                JOIN users actor ON actor.email = :actorEmail AND actor.enabled = true
                WHERE a.id = :applicationId
                  AND (
                      actor.role = 'PROGRAM_OFFICER'
                      OR (
                          actor.role = 'REVIEWER'
                          AND EXISTS (
                              SELECT 1
                              FROM reviewer_assignments assignment
                              WHERE assignment.application_id = a.id
                                AND assignment.reviewer_id = actor.id
                                AND assignment.removed_at IS NULL
                          )
                      )
                  )
                """)
                .param("applicationId", id)
                .param("actorEmail", principal.getName())
                .query((row, rowNumber) -> new ApplicationDetail(
                        row.getLong("id"),
                        row.getString("organization_name"),
                        row.getString("contact_email"),
                        row.getLong("round_id"),
                        row.getString("round_name"),
                        row.getBigDecimal("amount_requested"),
                        row.getObject("submission_date", LocalDate.class),
                        row.getLong("officer_id"),
                        row.getString("officer_name"),
                        row.getString("status"),
                        row.getBoolean("archived"),
                        row.getString("decision"),
                        row.getString("decision_notes")))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Application not found."));
    }

    @GetMapping("/api/applications/{id}/history")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApplicationHistory history(
            @PathVariable("id") long id, Principal principal) {
        getApplication(id, principal);

        List<TimelineEntry> timeline = jdbc.sql("""
                WITH entries AS (
                    SELECT id, actor_id, event_type, old_status, new_status,
                           event_details ->> 'reason' AS message,
                           CAST(event_details ->> 'assignmentId' AS bigint) AS assignment_id,
                           event_details ->> 'dueDate' AS due_date,
                           created_at
                    FROM application_events
                    WHERE application_id = :applicationId

                    UNION ALL

                    SELECT id, author_id, 'COMMENT', NULL, NULL,
                           comment_text, NULL, NULL, created_at
                    FROM application_comments
                    WHERE application_id = :applicationId
                )
                SELECT entries.*, actor.full_name AS actor_name,
                       reviewer.full_name AS reviewer_name
                FROM entries
                LEFT JOIN users actor ON actor.id = entries.actor_id
                LEFT JOIN reviewer_assignments assignment ON assignment.id = entries.assignment_id
                LEFT JOIN users reviewer ON reviewer.id = assignment.reviewer_id
                ORDER BY entries.created_at DESC, entries.event_type, entries.id DESC
                """)
                .param("applicationId", id)
                .query((row, rowNumber) -> new TimelineEntry(
                        row.getLong("id"),
                        row.getString("event_type"),
                        row.getString("actor_name"),
                        row.getString("old_status"),
                        row.getString("new_status"),
                        row.getString("message"),
                        row.getString("reviewer_name"),
                        row.getString("due_date"),
                        row.getObject("created_at", OffsetDateTime.class)))
                .list();

        List<CompletedReview> reviews = jdbc.sql("""
                SELECT review.id, reviewer.full_name, review.impact_score,
                       review.feasibility_score, review.budget_justification_score,
                       review.comments, review.completed_at
                FROM reviews review
                JOIN users reviewer ON reviewer.id = review.reviewer_id
                WHERE review.application_id = :applicationId
                  AND review.status = 'COMPLETED'
                ORDER BY review.completed_at, review.id
                """)
                .param("applicationId", id)
                .query((row, rowNumber) -> new CompletedReview(
                        row.getLong("id"),
                        row.getString("full_name"),
                        row.getInt("impact_score"),
                        row.getInt("feasibility_score"),
                        row.getInt("budget_justification_score"),
                        row.getString("comments"),
                        row.getObject("completed_at", OffsetDateTime.class)))
                .list();

        return new ApplicationHistory(timeline, reviews);
    }

    @PostMapping("/api/applications/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public void addComment(
            @PathVariable("id") long id,
            @Valid @RequestBody CommentRequest request,
            Principal principal) {
        jdbc.sql("SELECT id FROM grant_applications WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Application not found."));

        getApplication(id, principal);

        int written = jdbc.sql("""
                INSERT INTO application_comments (application_id, author_id, comment_text)
                SELECT :applicationId, id, :comment
                FROM users
                WHERE email = :authorEmail
                """)
                .param("applicationId", id)
                .param("comment", request.comment().trim())
                .param("authorEmail", principal.getName())
                .update();

        if (written != 1) {
            throw new IllegalStateException("Could not record the comment author.");
        }
    }

    public record CommentRequest(@NotBlank @Size(max = 3000) String comment) {}

    public record ApplicationHistory(
            List<TimelineEntry> timeline, List<CompletedReview> completedReviews) {}

    public record TimelineEntry(
            long id, String eventType, String actorName,
            String oldStatus, String newStatus, String message,
            String reviewerName, String dueDate, OffsetDateTime occurredAt) {}

    public record CompletedReview(
            long id, String reviewerName, int impactScore,
            int feasibilityScore, int budgetJustificationScore,
            String comments, OffsetDateTime completedAt) {}

    public record ApplicationDetail(
            long id,
            String organizationName,
            String contactEmail,
            long fundingRoundId,
            String fundingRoundName,
            BigDecimal amountRequested,
            LocalDate submissionDate,
            long owningOfficerId,
            String owningOfficerName,
            String status,
            boolean archived,
            String decision,
            String decisionNotes) {}

    public record CreateApplicationRequest(
            @NotBlank @Size(max = 200) String organizationName,
            @NotBlank @Email @Size(max = 255) String contactEmail,
            @NotNull @Positive Long fundingRoundId,
            @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2)
            BigDecimal amountRequested,
            @NotNull LocalDate submissionDate,
            @NotNull @Positive Long owningOfficerId) {}

    public record CreatedApplication(long id, String status) {}
}
