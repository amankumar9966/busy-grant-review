package com.busy.grant_review;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DashboardController {

    private static final String VISIBLE = """
            WITH visible AS (
                SELECT a.*, viewer.id AS viewer_id, viewer.role AS viewer_role
                FROM grant_applications a
                JOIN users viewer ON viewer.email = :email AND viewer.enabled = true
                WHERE NOT a.archived
                  AND (
                      viewer.role = 'PROGRAM_OFFICER'
                      OR EXISTS (
                          SELECT 1 FROM reviewer_assignments assignment
                          WHERE assignment.application_id = a.id
                            AND assignment.reviewer_id = viewer.id
                            AND assignment.removed_at IS NULL
                      )
                  )
            )
            """;

    private final JdbcClient jdbc;

    public DashboardController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/dashboard")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Dashboard dashboard(Principal principal) {
        String email = principal.getName();

        Headline headline = query(email, """
                SELECT
                    COUNT(*) FILTER (WHERE a.status <> 'DECIDED') AS open,
                    COUNT(*) FILTER (WHERE EXISTS (
                        SELECT 1 FROM reviewer_assignments assignment
                        WHERE assignment.application_id = a.id
                          AND assignment.removed_at IS NULL
                          AND assignment.due_date < CURRENT_DATE
                          AND (a.viewer_role = 'PROGRAM_OFFICER'
                               OR assignment.reviewer_id = a.viewer_id)
                          AND NOT EXISTS (
                              SELECT 1 FROM reviews r
                              WHERE r.assignment_id = assignment.id
                                AND r.status = 'COMPLETED'
                          )
                    )) AS overdue,
                    COUNT(*) FILTER (WHERE a.status = 'UNDER_REVIEW' AND (
                        SELECT COUNT(*)
                        FROM reviews r
                        JOIN reviewer_assignments assignment ON assignment.id = r.assignment_id
                        WHERE r.application_id = a.id
                          AND r.status = 'COMPLETED'
                          AND assignment.removed_at IS NULL
                          AND NOT EXISTS (
                              SELECT 1 FROM reviewer_conflicts conflict
                              WHERE conflict.application_id = r.application_id
                                AND conflict.reviewer_id = r.reviewer_id
                          )
                    ) >= 3) AS ready,
                    COALESCE(SUM(a.amount_requested) FILTER (
                        WHERE a.submission_date >= date_trunc('month', CURRENT_DATE::timestamp)
                          AND a.submission_date < date_trunc('month', CURRENT_DATE::timestamp)
                                                  + INTERVAL '1 month'
                    ), 0) AS requested
                FROM visible a
                """)
                .query((row, rowNumber) -> new Headline(
                        row.getLong("open"), row.getLong("overdue"),
                        row.getLong("ready"), row.getBigDecimal("requested")))
                .single();

        List<Count> byStatus = query(email, """
                SELECT states.status AS label, COUNT(a.id) AS total
                FROM (VALUES ('SUBMITTED', 1), ('ASSIGNED', 2),
                             ('UNDER_REVIEW', 3), ('DECIDED', 4)) states(status, position)
                LEFT JOIN visible a ON a.status = states.status
                GROUP BY states.status, states.position
                ORDER BY states.position
                """)
                .query((row, rowNumber) -> new Count(
                        row.getString("label"), row.getLong("total")))
                .list();

        List<RoundTotal> byFundingRound = query(email, """
                SELECT fr.name, COUNT(*) AS total, SUM(a.amount_requested) AS requested
                FROM visible a
                JOIN funding_rounds fr ON fr.id = a.funding_round_id
                GROUP BY fr.id, fr.name
                ORDER BY fr.name
                """)
                .query((row, rowNumber) -> new RoundTotal(
                        row.getString("name"), row.getLong("total"),
                        row.getBigDecimal("requested")))
                .list();

        List<Count> decisionsByWeek = query(email, """
                SELECT to_char(weeks.week_start, 'YYYY-MM-DD') AS label,
                       COUNT(a.id) AS total
                FROM generate_series(
                    date_trunc('week', CURRENT_DATE::timestamp) - INTERVAL '7 weeks',
                    date_trunc('week', CURRENT_DATE::timestamp),
                    INTERVAL '1 week'
                ) AS weeks(week_start)
                LEFT JOIN visible a
                    ON a.decided_at >= weeks.week_start
                    AND a.decided_at < weeks.week_start + INTERVAL '1 week'
                GROUP BY weeks.week_start
                ORDER BY weeks.week_start
                """)
                .query((row, rowNumber) -> new Count(
                        row.getString("label"), row.getLong("total")))
                .list();

        return new Dashboard(headline, byStatus, byFundingRound, decisionsByWeek);
    }

    private JdbcClient.StatementSpec query(String email, String sql) {
        return jdbc.sql(VISIBLE + sql).param("email", email);
    }

    public record Dashboard(
            Headline headline,
            List<Count> byStatus,
            List<RoundTotal> byFundingRound,
            List<Count> decisionsByWeek) {}

    public record Headline(
            long openApplications,
            long overdueApplications,
            long readyForDecision,
            BigDecimal amountRequestedThisMonth) {}

    public record Count(String label, long count) {}

    public record RoundTotal(String name, long count, BigDecimal amountRequested) {}
}