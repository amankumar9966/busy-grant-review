package com.busy.grant_review;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ApplicationListController {

    private static final Set<String> STATUSES =
            Set.of("SUBMITTED", "ASSIGNED", "UNDER_REVIEW", "DECIDED");

    private final JdbcClient jdbc;

    public ApplicationListController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/applications")
    public ApplicationPage listApplications(
            @RequestParam(name = "q", defaultValue = "") String search,
            @RequestParam(name = "roundId", required = false) Long roundId,
            @RequestParam(name = "officerId", required = false) Long officerId,
            @RequestParam(name = "status", defaultValue = "") String status,
            @RequestParam(name = "overdueOnly", defaultValue = "false") boolean overdueOnly,
            @RequestParam(name = "includeArchived", defaultValue = "false") boolean includeArchived,
            @RequestParam(name = "sortBy", defaultValue = "submissionDate") String sortBy,
            @RequestParam(name = "direction", defaultValue = "desc") String direction,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "12") int pageSize,
            Principal principal) {

        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Use page >= 1 and a page size from 1 to 100.");
        }
        if (!status.isEmpty() && !STATUSES.contains(status)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Choose a valid application status.");
        }

        String order = sortOrder(sortBy, direction);

        String sql = """
                WITH filtered AS (
                    SELECT a.id, a.organization_name, a.contact_email,
                           fr.name AS round_name, owner.full_name AS officer_name,
                           a.amount_requested, a.submission_date, a.status, a.archived,
                           own.due_date AS review_due_date, review_state.overdue
                    FROM grant_applications a
                    JOIN funding_rounds fr ON fr.id = a.funding_round_id
                    JOIN users owner ON owner.id = a.owning_officer_id
                    JOIN users actor ON actor.email = :email AND actor.enabled = true
                    LEFT JOIN reviewer_assignments own
                        ON actor.role = 'REVIEWER'
                        AND own.application_id = a.id
                        AND own.reviewer_id = actor.id
                        AND own.removed_at IS NULL
                    CROSS JOIN LATERAL (
                        SELECT EXISTS (
                            SELECT 1
                            FROM reviewer_assignments pending
                            WHERE pending.application_id = a.id
                              AND pending.removed_at IS NULL
                              AND pending.due_date < CURRENT_DATE
                              AND (actor.role = 'PROGRAM_OFFICER'
                                   OR pending.reviewer_id = actor.id)
                              AND NOT EXISTS (
                                  SELECT 1 FROM reviews r
                                  WHERE r.assignment_id = pending.id
                                    AND r.status = 'COMPLETED'
                              )
                        ) AS overdue
                    ) review_state
                    WHERE (actor.role = 'PROGRAM_OFFICER' OR own.id IS NOT NULL)
                      AND (:includeArchived OR NOT a.archived)
                      AND (:search = ''
                           OR strpos(lower(a.organization_name), lower(:search)) > 0
                           OR strpos(lower(a.contact_email), lower(:search)) > 0)
                      AND (CAST(:roundId AS bigint) IS NULL OR a.funding_round_id = :roundId)
                      AND (CAST(:officerId AS bigint) IS NULL OR a.owning_officer_id = :officerId)
                      AND (:status = '' OR a.status = :status)
                      AND (NOT :overdueOnly OR review_state.overdue)
                ),
                paged AS (
                    SELECT *
                    FROM filtered
                    ORDER BY %s
                    LIMIT :pageSize OFFSET :offset
                )
                SELECT totals.total_count, paged.*
                FROM (SELECT COUNT(*) AS total_count FROM filtered) totals
                LEFT JOIN paged ON true
                ORDER BY %s
                """.formatted(order, order);

        List<PageRow> rows = jdbc.sql(sql)
                .param("email", principal.getName())
                .param("search", search.trim())
                .param("roundId", roundId)
                .param("officerId", officerId)
                .param("status", status)
                .param("overdueOnly", overdueOnly)
                .param("includeArchived", includeArchived)
                .param("pageSize", pageSize)
                .param("offset", (long) (page - 1) * pageSize)
                .query((row, rowNumber) -> new PageRow(
                        row.getLong("total_count"),
                        row.getObject("id") == null ? null : new ApplicationSummary(
                                row.getLong("id"),
                                row.getString("organization_name"),
                                row.getString("contact_email"),
                                row.getString("round_name"),
                                row.getString("officer_name"),
                                row.getBigDecimal("amount_requested"),
                                row.getObject("submission_date", LocalDate.class),
                                row.getString("status"),
                                row.getBoolean("archived"),
                                row.getObject("review_due_date", LocalDate.class),
                                row.getBoolean("overdue"))))
                .list();

        List<ApplicationSummary> items = rows.stream()
                .map(PageRow::application)
                .filter(Objects::nonNull)
                .toList();

        return new ApplicationPage(items, rows.getFirst().total(), page, pageSize);
    }

    @GetMapping("/api/application-owners")
    public List<OwnerOption> listVisibleOwners(Principal principal) {
        return jdbc.sql("""
                SELECT DISTINCT owner.id, owner.full_name
                FROM grant_applications a
                JOIN users owner ON owner.id = a.owning_officer_id
                JOIN users actor ON actor.email = :email AND actor.enabled = true
                WHERE actor.role = 'PROGRAM_OFFICER'
                   OR EXISTS (
                       SELECT 1 FROM reviewer_assignments assignment
                       WHERE assignment.application_id = a.id
                         AND assignment.reviewer_id = actor.id
                         AND assignment.removed_at IS NULL
                   )
                ORDER BY owner.full_name, owner.id
                """)
                .param("email", principal.getName())
                .query((row, rowNumber) -> new OwnerOption(
                        row.getLong("id"), row.getString("full_name")))
                .list();
    }

    public record OwnerOption(long id, String fullName) {}

    private String sortOrder(String sortBy, String direction) {
        String column = switch (sortBy) {
            case "submissionDate" -> "submission_date";
            case "amountRequested" -> "amount_requested";
            case "status" -> """
                    CASE status WHEN 'SUBMITTED' THEN 1 WHEN 'ASSIGNED' THEN 2
                    WHEN 'UNDER_REVIEW' THEN 3 WHEN 'DECIDED' THEN 4 END
                    """.strip();
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Choose a valid sort field.");
        };

        String sortDirection = switch (direction) {
            case "asc" -> "ASC";
            case "desc" -> "DESC";
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Sort direction must be asc or desc.");
        };

        return column + " " + sortDirection + ", id ASC";
    }

    public record ApplicationPage(
            List<ApplicationSummary> items, long total, int page, int pageSize) {}

    public record ApplicationSummary(
            long id, String organizationName, String contactEmail,
            String fundingRoundName, String owningOfficerName,
            BigDecimal amountRequested, LocalDate submissionDate,
            String status, boolean archived,
            LocalDate reviewDueDate, boolean overdue) {}

    private record PageRow(long total, ApplicationSummary application) {}
}
