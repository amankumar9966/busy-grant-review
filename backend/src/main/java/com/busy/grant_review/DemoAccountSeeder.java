package com.busy.grant_review;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
@Profile("demo")
public class DemoAccountSeeder {

    @Bean
    ApplicationRunner seedDemoAccounts(
            JdbcClient jdbc,
            PasswordEncoder encoder,
            DemoFixtureSeeder fixtures,
            @Value("${DEMO_PASSWORD}") String password) {
        return args -> {
            addAccount(jdbc, "Demo Officer", "officer@demo.example",
                    "PROGRAM_OFFICER", encoder.encode(password));
            addAccount(jdbc, "Demo Reviewer", "reviewer@demo.example",
                    "REVIEWER", encoder.encode(password));
            addAccount(jdbc, "Demo Reviewer Two", "reviewer2@demo.example",
                    "REVIEWER", encoder.encode(password));
            addAccount(jdbc, "Demo Reviewer Three", "reviewer3@demo.example",
                    "REVIEWER", encoder.encode(password));

            jdbc.sql("""
                    INSERT INTO funding_rounds (name)
                    VALUES ('Community Grants')
                    ON CONFLICT (name) DO NOTHING
                    """)
                    .update();
            fixtures.seed();
        };
    }

    private void addAccount(
            JdbcClient jdbc,
            String name,
            String email,
            String role,
            String passwordHash) {
        jdbc.sql("""
                INSERT INTO users (full_name, email, role, password_hash)
                VALUES (:name, :email, :role, :passwordHash)
                ON CONFLICT (email) DO NOTHING
                """)
                .param("name", name)
                .param("email", email)
                .param("role", role)
                .param("passwordHash", passwordHash)
                .update();
    }
}