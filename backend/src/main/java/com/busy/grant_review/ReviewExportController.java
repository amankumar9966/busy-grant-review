package com.busy.grant_review;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ReviewExportController {

    private final JdbcClient jdbc;

    public ReviewExportController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/funding-rounds/{roundId}/completed-reviews.csv")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    public ResponseEntity<String> export(@PathVariable("roundId") long roundId) {
        boolean roundExists = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM funding_rounds WHERE id = :roundId)
                """)
                .param("roundId", roundId)
                .query(Boolean.class)
                .single();

        if (!roundExists) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Funding round not found.");
        }

        List<List<String>> rows = jdbc.sql("""
                SELECT a.id AS application_id, a.organization_name,
                       r.id AS review_id, reviewer.full_name AS reviewer_name,
                       score.criterion, score.value, r.comments, r.completed_at
                FROM reviews r
                JOIN grant_applications a ON a.id = r.application_id
                JOIN users reviewer ON reviewer.id = r.reviewer_id
                CROSS JOIN LATERAL (
                    VALUES ('Impact', r.impact_score, 1),
                           ('Feasibility', r.feasibility_score, 2),
                           ('Budget Justification', r.budget_justification_score, 3)
                ) score(criterion, value, position)
                WHERE a.funding_round_id = :roundId
                  AND r.status = 'COMPLETED'
                ORDER BY a.id, r.id, score.position
                """)
                .param("roundId", roundId)
                .query((row, rowNumber) -> List.of(
                        row.getString("application_id"),
                        row.getString("organization_name"),
                        row.getString("review_id"),
                        row.getString("reviewer_name"),
                        row.getString("criterion"),
                        row.getString("value"),
                        row.getString("comments"),
                        row.getObject("completed_at", OffsetDateTime.class).toString()))
                .list();

        StringBuilder csv = new StringBuilder(
                "application_id,organization,review_id,reviewer,criterion,score,comments,completed_at\r\n");

        for (List<String> row : rows) {
            csv.append(row.stream()
                    .map(this::csvCell)
                    .collect(Collectors.joining(",")));
            csv.append("\r\n");
        }

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"funding-round-" + roundId + "-reviews.csv\"")
                .body(csv.toString());
    }

    private String csvCell(String value) {
        String leading = value.stripLeading();
        boolean startsWithFormula = !leading.isEmpty()
                && "=+-@".indexOf(leading.charAt(0)) >= 0;

        if (startsWithFormula || value.startsWith("\t")
                || value.startsWith("\r") || value.startsWith("\n")) {
            value = "'" + value;
        }

        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}