# Schema

Types are PostgreSQL types. Columns are required unless marked optional. Application IDs are generated BIGINT identities. Flyway separately maintains its migration history.

| Table | Columns |
| --- | --- |
| `users` | `id BIGINT` PK, `full_name VARCHAR(120)`, `email VARCHAR(255)` unique, `password_hash VARCHAR(255)`, `role VARCHAR(30)`, `enabled BOOLEAN`, `created_at TIMESTAMPTZ`, `updated_at TIMESTAMPTZ`. |
| `funding_rounds` | `id BIGINT` PK, `name VARCHAR(120)` unique, `start_date DATE` optional, `end_date DATE` optional, `created_at TIMESTAMPTZ`. |
| `grant_applications` | `id BIGINT` PK, `organization_name VARCHAR(200)`, `contact_email VARCHAR(255)`, `funding_round_id BIGINT` FK, `amount_requested NUMERIC(14,2)`, `submission_date DATE`, `owning_officer_id BIGINT` FK, `status VARCHAR(30)`, `archived BOOLEAN`, `decision VARCHAR(30)` optional, `decision_notes TEXT` optional, `decided_by BIGINT` optional FK, `decided_at TIMESTAMPTZ` optional, `created_at TIMESTAMPTZ`, `updated_at TIMESTAMPTZ`. |
| `reviewer_conflicts` | `id BIGINT` PK, `application_id BIGINT` FK, `reviewer_id BIGINT` FK, `reason VARCHAR(1000)`, `declared_at TIMESTAMPTZ`. Unique by application and reviewer. |
| `reviewer_assignments` | `id BIGINT` PK, `application_id BIGINT` FK, `reviewer_id BIGINT` FK, `assigned_by BIGINT` FK, `assigned_at TIMESTAMPTZ`, `due_date DATE`, `removed_at TIMESTAMPTZ` optional, `removed_by BIGINT` optional FK, `due_date_revision BIGINT`. Only one nonremoved row per application and reviewer. |
| `reviews` | `id BIGINT` PK, `assignment_id BIGINT`, `application_id BIGINT`, `reviewer_id BIGINT`, `impact_score SMALLINT` optional, `feasibility_score SMALLINT` optional, `budget_justification_score SMALLINT` optional, `comments TEXT` optional while a draft, `status VARCHAR(20)`, `created_at TIMESTAMPTZ`, `updated_at TIMESTAMPTZ`, `completed_at TIMESTAMPTZ` optional. The three identity fields form a composite FK to the assignment. Application and reviewer are unique as a pair. |
| `application_comments` | `id BIGINT` PK, `application_id BIGINT` FK, `author_id BIGINT` FK, `comment_text TEXT`, `created_at TIMESTAMPTZ`. |
| `application_events` | `id BIGINT` PK, `application_id BIGINT` FK, `actor_id BIGINT` optional FK, `event_type VARCHAR(50)`, `old_status VARCHAR(30)` optional, `new_status VARCHAR(30)` optional, `event_details JSONB`, `created_at TIMESTAMPTZ`. |
| `overdue_alerts` | `id BIGINT` PK, `assignment_id BIGINT` FK, `due_date_snapshot DATE`, `dismissed_at TIMESTAMPTZ` optional, `dismissed_by BIGINT` optional FK, `created_at TIMESTAMPTZ`, `due_date_revision BIGINT`. Unique by assignment and due-date snapshot. A dismissal matches the current revision. |

The Flyway-owned `flyway_schema_history` has `installed_rank INTEGER` PK, `version VARCHAR(50)` optional, `description VARCHAR(200)`, `type VARCHAR(20)`, `script VARCHAR(1000)`, `checksum INTEGER` optional, `installed_by VARCHAR(100)`, `installed_on TIMESTAMP WITHOUT TIME ZONE`, `execution_time INTEGER`, and `success BOOLEAN`.

## Relationships

A round and an owning officer each have many applications. Applications and reviewers are many-to-many through assignments and, independently, through declared conflicts. An assignment can have a review. The unique application-reviewer pair limits each reviewer to one review per application, including after reassignment. An application has many timeline events and comments. An assignment can have alert dismissals for multiple due dates.

## Constraints and duplicated fields

PostgreSQL enforces foreign keys, uniqueness, positive amounts, valid roles and statuses, score bounds, and the required fields of a completed review. It prevents updates and deletes of completed reviews, application comments, and audit events. Assignment triggers preserve assignment identity, lock completed assignments, and advance the due-date revision on a real date change.

The application enforces role and visibility rules, the five-assignment cap, conflicts, and permissible lifecycle moves. Cross-row checks and writes use transactions and explicit row locks. A completed review still has an assignment row, but it releases one slot of active reviewer capacity.

`reviews` repeats the application and reviewer IDs so their pair can be constrained directly. The composite FK keeps those values aligned with the assignment. The application retains its current status for queries and separately records old and new status in append-only events. Alert dismissals retain the due date and the revision observed when dismissed.

## At 100× the data

Substring search over organization and email, exact totals, and high offsets become expensive as the application table grows. A trigram index and keyset pagination would be the first list changes. Large bulk runs would also spend time doing one transaction per pair and accumulating the result in memory. Streaming CSV and asynchronous bulk jobs would help when rounds grow beyond the synchronous workflow.
