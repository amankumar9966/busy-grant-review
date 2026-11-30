package com.busy.grant_review;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
public class DemoFixtureSeeder {

    private final JdbcClient jdbc;

    public DemoFixtureSeeder(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void seed() {
        // Claim the fixture round once. A failed seed rolls back this insert too.
        Optional<Long> community = jdbc.sql("""
                INSERT INTO funding_rounds (name)
                VALUES ('Community Action Demo')
                ON CONFLICT (name) DO NOTHING
                RETURNING id
                """)
                .query(Long.class)
                .optional();
        if (community.isEmpty()) {
            return;
        }

        long local = getOrCreateRound("Neighborhood Futures Demo");
        long officer = userId("officer@demo.example");
        List<Long> reviewers = List.of(userId("reviewer@demo.example"),
                userId("reviewer2@demo.example"), userId("reviewer3@demo.example"));
        LocalDate today = jdbc.sql("SELECT CURRENT_DATE").query(LocalDate.class).single();

        long harbor = application(community.get(), officer, "Harbor Food Collective", "42500.75", today.minusDays(5));
        pending(harbor, officer, reviewers, today.minusDays(1), today.minusDays(4), true);

        long cedar = application(community.get(), officer, "Cedar Youth Network", "18000.00", today.minusDays(3));
        pending(cedar, officer, reviewers.reversed(), today.plusDays(5), today.minusDays(2), false);

        reviewed(community.get(), officer, reviewers, "Open Door Legal Aid", "27000.00", today.minusDays(1), null);
        conflictExample(community.get(), officer, reviewers.getFirst(), today);

        for (String name : List.of("Northside Learning Lab", "Sunrise Community Kitchen",
                "Bridge Neighborhood Care", "Clearwater Access Network", "West Hill Resource Center",
                "Maple Street Arts Council", "Common Ground Workshop")) {
            application(community.get(), officer, name, "12500.50", today.minusDays(2));
        }
        long archived = application(community.get(), officer, "Paper Lantern Arts", "7200.00", today.minusDays(8));
        jdbc.sql("UPDATE grant_applications SET archived = true, updated_at = :time WHERE id = :id")
                .param("time", at(today.minusDays(2), 12))
                .param("id", archived)
                .update();
        event(archived, officer, "ARCHIVED", null, null, at(today.minusDays(2), 12));

        reviewed(local, officer, reviewers, "Oak Literacy Project", "16500.00", today.minusDays(4), "APPROVED");
        reviewed(local, officer, reviewers, "Greenway Garden Trust", "32700.00", today.minusDays(13), "APPROVED");
        reviewed(local, officer, reviewers, "Soundside Art Center", "21200.00", today.minusDays(27), "REJECTED");
        reviewed(local, officer, reviewers, "Watershed Education Group", "33100.00", today.minusDays(42), "APPROVED");
    }

    private long application(long round, long officer, String name, String total, LocalDate submitted) {
        OffsetDateTime created = at(submitted, 10);
        String email = "grants@" + name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "") + ".example";
        long id = jdbc.sql("""
                INSERT INTO grant_applications (
                    organization_name, contact_email, funding_round_id, amount_requested,
                    submission_date, owning_officer_id, created_at, updated_at
                )
                VALUES (:name, :email, :round, :amount, :submitted, :officer, :created, :created)
                RETURNING id
                """)
                .param("name", name)
                .param("email", email)
                .param("round", round)
                .param("amount", new BigDecimal(total))
                .param("submitted", submitted)
                .param("officer", officer)
                .param("created", created)
                .query(Long.class).single();
        event(id, officer, "CREATED", null, "SUBMITTED", created);
        return id;
    }

    private void pending(long application, long officer, List<Long> reviewers,
                         LocalDate due, LocalDate assigned, boolean started) {
        for (long reviewer : reviewers) {
            if (!hasCapacity(reviewer)) {
                continue;
            }
            long assignment = assignment(application, officer, reviewer, due, at(assigned, 10), null);
            transition(application, officer, "SUBMITTED", "ASSIGNED", at(assigned, 10));
            if (started) {
                transition(application, officer, "ASSIGNED", "UNDER_REVIEW", at(assigned, 11));
                jdbc.sql("""
                        INSERT INTO reviews (
                            assignment_id, application_id, reviewer_id, impact_score,
                            comments, created_at, updated_at
                        )
                        VALUES (:assignment, :application, :reviewer, 4,
                                'The outreach plan looks promising.', :time, :time)
                        """)
                        .param("assignment", assignment)
                        .param("application", application)
                        .param("reviewer", reviewer)
                        .param("time", at(assigned, 12))
                        .update();
            }
            return;
        }
    }

    private void reviewed(long round, long officer, List<Long> reviewers, String name,
                          String amount, LocalDate reference, String decision) {
        long application = application(round, officer, name, amount, reference.minusDays(12));
        OffsetDateTime assigned = at(reference.minusDays(10), 10);
        LocalDate due = reference.minusDays(1);
        transition(application, officer, "SUBMITTED", "ASSIGNED", assigned);
        for (long reviewer : reviewers) {
            assignment(application, officer, reviewer, due, assigned, null);
        }
        transition(application, officer, "ASSIGNED", "UNDER_REVIEW", at(reference.minusDays(8), 11));
        jdbc.sql("""
                INSERT INTO reviews (
                    assignment_id, application_id, reviewer_id, impact_score, feasibility_score,
                    budget_justification_score, comments, status, completed_at, created_at, updated_at
                )
                SELECT id, application_id, reviewer_id, 5, 4, 4,
                       'Clear community goals and a feasible delivery plan.',
                       'COMPLETED', :completed, :completed, :completed
                FROM reviewer_assignments
                WHERE application_id = :application
                """)
                .param("application", application)
                .param("completed", at(reference.minusDays(2), 14))
                .update();
        for (long reviewer : reviewers) {
            event(application, reviewer, "REVIEW_COMPLETED", null, null, at(reference.minusDays(2), 14));
        }

        if (decision != null) {
            jdbc.sql("""
                    UPDATE grant_applications
                    SET status = 'DECIDED', decision = :decision,
                        decision_notes = 'Three independent reviews completed.',
                        decided_by = :officer, decided_at = :time, updated_at = :time
                    WHERE id = :application
                    """)
                    .param("application", application)
                    .param("officer", officer)
                    .param("decision", decision)
                    .param("time", at(reference, 15))
                    .update();
            event(application, officer, "STATUS_CHANGED", "UNDER_REVIEW", "DECIDED", at(reference, 15));
        }
    }

    private void conflictExample(long round, long officer, long reviewer, LocalDate today) {
        long application = application(round, officer, "Riverbend Mutual Aid", "9800.10", today.minusDays(4));
        OffsetDateTime assigned = at(today.minusDays(3), 10);
        OffsetDateTime removed = at(today.minusDays(2), 11);
        long assignment = assignment(application, officer, reviewer, today.plusDays(3), assigned, removed);
        transition(application, officer, "SUBMITTED", "ASSIGNED", assigned);
        jdbc.sql("""
                INSERT INTO reviewer_conflicts (application_id, reviewer_id, reason, declared_at)
                VALUES (:application, :reviewer, :reason, :time)
                """)
                .param("application", application)
                .param("reviewer", reviewer)
                .param("reason", "The reviewer serves on the applicant board.")
                .param("time", removed)
                .update();
        jdbc.sql("""
                INSERT INTO application_events (application_id, actor_id, event_type, event_details, created_at)
                VALUES
                    (:application, :reviewer, 'CONFLICT_DECLARED',
                     jsonb_build_object('reason', 'The reviewer serves on the applicant board.'), :time),
                    (:application, :reviewer, 'REVIEWER_REMOVED',
                     jsonb_build_object('assignmentId', CAST(:assignment AS bigint)), :time)
                """)
                .param("application", application)
                .param("reviewer", reviewer)
                .param("assignment", assignment)
                .param("time", removed)
                .update();
    }

    private long assignment(long application, long officer, long reviewer, LocalDate due,
                            OffsetDateTime assigned, OffsetDateTime removed) {
        Long removedBy = removed == null ? null : reviewer;
        long id = jdbc.sql("""
                INSERT INTO reviewer_assignments (
                    application_id, reviewer_id, assigned_by, due_date, assigned_at, removed_at, removed_by
                )
                VALUES (:application, :reviewer, :officer, :due, :assigned, :removed, :removedBy)
                RETURNING id
                """)
                .param("application", application)
                .param("reviewer", reviewer)
                .param("officer", officer)
                .param("due", due)
                .param("assigned", assigned)
                .param("removed", removed)
                .param("removedBy", removedBy)
                .query(Long.class).single();
        jdbc.sql("""
                INSERT INTO application_events (application_id, actor_id, event_type, event_details, created_at)
                VALUES (:application, :officer, 'REVIEWER_ASSIGNED',
                        jsonb_build_object('assignmentId', CAST(:id AS bigint), 'dueDate', CAST(:due AS date)),
                        :assigned)
                """)
                .param("application", application)
                .param("officer", officer)
                .param("id", id)
                .param("due", due)
                .param("assigned", assigned)
                .update();
        return id;
    }

    private boolean hasCapacity(long reviewer) {
        jdbc.sql("SELECT id FROM users WHERE id = :reviewer FOR UPDATE")
                .param("reviewer", reviewer).query(Long.class).single();
        return jdbc.sql("""
                SELECT COUNT(*) < 5 FROM reviewer_assignments a
                WHERE a.reviewer_id = :reviewer AND a.removed_at IS NULL
                  AND NOT EXISTS (
                      SELECT 1 FROM reviews r WHERE r.assignment_id = a.id AND r.status = 'COMPLETED'
                  )
                """).param("reviewer", reviewer).query(Boolean.class).single();
    }

    private void transition(long application, long actor, String oldStatus, String newStatus, OffsetDateTime time) {
        jdbc.sql("""
                UPDATE grant_applications SET status = :status, updated_at = :time WHERE id = :application
                """)
                .param("application", application)
                .param("status", newStatus)
                .param("time", time)
                .update();
        event(application, actor, "STATUS_CHANGED", oldStatus, newStatus, time);
    }

    private void event(long application, long actor, String kind, String oldStatus,
                       String newStatus, OffsetDateTime time) {
        jdbc.sql("""
                INSERT INTO application_events (application_id, actor_id, event_type, old_status, new_status, created_at)
                VALUES (:application, :actor, :kind, :oldStatus, :newStatus, :time)
                """)
                .param("application", application)
                .param("actor", actor)
                .param("kind", kind)
                .param("oldStatus", oldStatus)
                .param("newStatus", newStatus)
                .param("time", time)
                .update();
    }

    private long getOrCreateRound(String name) {
        jdbc.sql("INSERT INTO funding_rounds (name) VALUES (:name) ON CONFLICT (name) DO NOTHING")
                .param("name", name).update();
        return jdbc.sql("SELECT id FROM funding_rounds WHERE name = :name")
                .param("name", name).query(Long.class).single();
    }

    private long userId(String email) {
        return jdbc.sql("SELECT id FROM users WHERE email = :email")
                .param("email", email).query(Long.class).single();
    }

    private static OffsetDateTime at(LocalDate date, int hour) {
        return date.atTime(hour, 0).atOffset(ZoneOffset.UTC);
    }
}
