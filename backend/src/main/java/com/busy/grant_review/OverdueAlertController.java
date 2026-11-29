package com.busy.grant_review;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/alerts")
@PreAuthorize("hasRole('PROGRAM_OFFICER')")
public class OverdueAlertController {

    private static final String OVERDUE = """
            assignment.removed_at IS NULL
            AND assignment.due_date < CURRENT_DATE
            AND NOT EXISTS (
                SELECT 1 FROM reviews r
                WHERE r.assignment_id = assignment.id AND r.status = 'COMPLETED'
            )
            """;

    private final JdbcClient jdbc;

    public OverdueAlertController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public AlertList list() {
        List<OverdueAlert> alerts = jdbc.sql("""
                SELECT assignment.id AS assignment_id, assignment.application_id,
                       application.organization_name, reviewer.full_name,
                       assignment.due_date, assignment.due_date_revision
                FROM reviewer_assignments assignment
                JOIN grant_applications application ON application.id = assignment.application_id
                JOIN users reviewer ON reviewer.id = assignment.reviewer_id
                WHERE %s
                  AND NOT EXISTS (
                      SELECT 1 FROM overdue_alerts dismissed
                      WHERE dismissed.assignment_id = assignment.id
                        AND dismissed.due_date_snapshot = assignment.due_date
                        AND dismissed.due_date_revision = assignment.due_date_revision
                        AND dismissed.dismissed_at IS NOT NULL
                  )
                ORDER BY assignment.due_date, assignment.id
                """.formatted(OVERDUE))
                .query((row, rowNumber) -> new OverdueAlert(
                        row.getLong("assignment_id"),
                        row.getLong("application_id"),
                        row.getString("organization_name"),
                        row.getString("full_name"),
                        row.getObject("due_date", LocalDate.class),
                        row.getLong("due_date_revision")))
                .list();

        return new AlertList(alerts.size(), alerts);
    }

    @PostMapping("/{assignmentId}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
        public void dismiss(
            @PathVariable("assignmentId") long assignmentId,
            @Valid @RequestBody DismissRequest request,
            Principal principal) {
        jdbc.sql("""
                SELECT id FROM reviewer_assignments
                WHERE id = :assignmentId
                FOR UPDATE
                """)
                .param("assignmentId", assignmentId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Assignment not found."));

        int written = jdbc.sql("""
                INSERT INTO overdue_alerts (
                    assignment_id, due_date_snapshot, due_date_revision,
                    dismissed_at, dismissed_by
                )
                SELECT assignment.id, assignment.due_date, assignment.due_date_revision,
                       CURRENT_TIMESTAMP, officer.id
                FROM reviewer_assignments assignment
                JOIN users officer ON officer.email = :email
                WHERE assignment.id = :assignmentId
                  AND assignment.due_date_revision = :revision
                  AND %s
                ON CONFLICT (assignment_id, due_date_snapshot) DO UPDATE
                SET due_date_revision = EXCLUDED.due_date_revision,
                    dismissed_at = EXCLUDED.dismissed_at,
                    dismissed_by = EXCLUDED.dismissed_by
                """.formatted(OVERDUE))
                .param("assignmentId", assignmentId)
                .param("revision", request.dueDateRevision())
                .param("email", principal.getName())
                .update();

        if (written == 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This alert changed or is no longer overdue. Refresh the alerts list.");
        }
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleAlertError(
            ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).body(exception.getBody());
    }

    public record DismissRequest(@NotNull @Positive Long dueDateRevision) {}

    public record AlertList(int count, List<OverdueAlert> items) {}

    public record OverdueAlert(
            long assignmentId, long applicationId, String organizationName,
            String reviewerName, LocalDate dueDate, long dueDateRevision) {}
}