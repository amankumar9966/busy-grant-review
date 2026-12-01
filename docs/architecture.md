# Architecture

Locally, Vite serves React and forwards `/api` requests to Spring Boot. For a hosted build, the Dockerfile builds React and packages its assets into Spring Boot. The browser uses the same origin for the application, JSON API, and session cookie. Hash navigation lets a user refresh an application detail view without requiring a server rewrite for each React route.

Spring Security authenticates email and password against PostgreSQL using BCrypt through the configured user lookup. A successful browser login creates a server-side HTTP session. For writes, React requests a CSRF token and includes it with the session cookie. Role checks live in Spring Security. SQL further scopes application access to the caller's officer role or a current assignment. Controllers use `JdbcClient` for bound SQL, and PostgreSQL stores application data, reviews, and audit events. Flyway applies and verifies schema versions at startup. The readiness endpoint signals once startup and the optional demo seed have finished.

## Representative request: bulk reviewer assignment

1. An officer selects a round, reviewers, and a due date in **Round tools**. React sends a CSRF-protected POST to `/api/assignments/bulk`.
2. Spring verifies the session and officer role. The controller validates the round and reviewer accounts, then iterates over application and reviewer pairs.
3. Each pair runs the same logic as single assignment in a separate transaction. The code locks the application and reviewer rows, checks conflicts and active workload, and writes the assignment and matching timeline events. The first assignment moves a submitted application to Assigned.
4. The API returns the outcome of each pair. Existing assignments count as successful retries and keep their due dates. Conflict and workload refusals are shown next to successful assignments.

## Scope

The demo provisions accounts and round data through a startup profile. Applicant registration, notifications, and configurable rubrics were outside the core workflow. Production serves the React assets and API from one free Render Docker web service, backed by a Neon Free PostgreSQL database. Sessions live in the application process, so a restart can require signing in again.
