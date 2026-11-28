package com.busy.grant_review;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ProgramOfficerController {

    private final JdbcClient jdbc;

    public ProgramOfficerController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/program-officers")
    @PreAuthorize("hasRole('PROGRAM_OFFICER')")
    public List<OfficerOption> listProgramOfficers() {
        return jdbc.sql("""
                SELECT id, full_name
                FROM users
                WHERE role = 'PROGRAM_OFFICER' AND enabled = true
                ORDER BY full_name, id
                """)
                .query((row, rowNumber) -> new OfficerOption(
                        row.getLong("id"),
                        row.getString("full_name")))
                .list();
    }

    public record OfficerOption(long id, String fullName) {}
}