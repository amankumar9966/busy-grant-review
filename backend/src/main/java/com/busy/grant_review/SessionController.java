package com.busy.grant_review;

import java.security.Principal;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class SessionController {

    private final JdbcClient jdbc;

    public SessionController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/session")
    public SignedInUser currentUser(Principal principal) {
        return jdbc.sql("""
                SELECT id, full_name, email, role
                FROM users
                WHERE email = :email AND enabled = true
                """)
                .param("email", principal.getName())
                .query((row, rowNumber) -> new SignedInUser(
                        row.getLong("id"),
                        row.getString("full_name"),
                        row.getString("email"),
                        row.getString("role")))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Account unavailable."));
    }

    public record SignedInUser(long id, String fullName, String email, String role) {}
}