package com.busy.grant_review;

import java.security.Principal;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ApplicationLifecycleController {

    private final JdbcClient jdbc;

    public ApplicationLifecycleController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @PostMapping("/api/applications/{id}/start-review")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void startReview(@PathVariable("id") long id, Principal principal) {
        String currentStatus = lockStatus(id);

        if (!"ASSIGNED".equals(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only an ASSIGNED application can move to UNDER_REVIEW. "
                            + "Current status: " + currentStatus + ".");
        }

        boolean hasAssignment = jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1
                    FROM reviewer_assignments
                    WHERE application_id = :applicationId
                      AND removed_at IS NULL
                )
                """)
                .param("applicationId", id)
                .query(Boolean.class)
                .single();

        if (!hasAssignment) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Assign at least one reviewer before starting review.");
        }

        jdbc.sql("""
                UPDATE grant_applications
                SET status = 'UNDER_REVIEW', updated_at = CURRENT_TIMESTAMP
                WHERE id = :applicationId
                """)
                .param("applicationId", id)
                .update();

        recordStatusChange(id, principal.getName(), currentStatus, "UNDER_REVIEW");
    }

    private String lockStatus(long id) {
        return jdbc.sql("""
                SELECT status
                FROM grant_applications
                WHERE id = :applicationId
                FOR UPDATE
                """)
                .param("applicationId", id)
                .query(String.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Application not found."));
    }

    private void recordStatusChange(
            long id, String actorEmail, String oldStatus, String newStatus) {
        int eventsWritten = jdbc.sql("""
                INSERT INTO application_events (
                    application_id, actor_id, event_type, old_status, new_status
                )
                SELECT :applicationId, id, 'STATUS_CHANGED', :oldStatus, :newStatus
                FROM users
                WHERE email = :actorEmail
                """)
                .param("applicationId", id)
                .param("actorEmail", actorEmail)
                .param("oldStatus", oldStatus)
                .param("newStatus", newStatus)
                .update();

        if (eventsWritten != 1) {
            throw new IllegalStateException("Could not record the status change.");
        }
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleLifecycleError(
            ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).body(exception.getBody());
    }
}