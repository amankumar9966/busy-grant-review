# Build plan

I began with the assignment brief and chose React and Java with Spring Boot after discussing my comfort with the stack in ChatGPT. I generated the backend scaffold with Spring Initializr, created the PostgreSQL database, and configured the connection. Then I continued the same repository in a guided session and verified the Flyway startup before building the API and browser features.

I used the assignment's 12-hour budget to plan the work. My estimate through local implementation and demo fixtures was approximately **11 active hours**. The final active-time estimate after deployment and hosted verification was **12 hours**. I tracked time as a total. The per-block estimates below are planning numbers. The commit history and test transcripts show the order of the work.

| Block | Planned | What was built and verified |
| --- | --- | --- |
| Database foundation | 1 hour | Started Spring Boot against PostgreSQL, applied the first Flyway migration, and traced a read-only funding-round endpoint. |
| Accounts and application management | 2 hours | Tested login, 401 and 403 responses, exact decimal storage, officer edits, and archive and restore. |
| Assignments, review, and decision | 2.5 hours | Added review and conflict rules, locked completed reviews, and verified the decision gate with one and then three completed reviews. |
| List, history, and browser workflow | 2 hours | Added scoped searches, pagination, history, React sessions, application forms, and review controls. Verified draft reload after a browser refresh. |
| Reporting, alerts, and demo | 2 hours | Tested the bulk success and refusal report, criterion CSV, alerts returning at a new revision, and repeatable fixtures on an empty database. |
| Submission and hosting | 2.5 hours | Packaged the app, published the Git history, and deployed to Render with Neon. Used the first startup failure to diagnose a PostgreSQL authentication issue, then checked the live readiness endpoint, both roles, and the decision-ready demo. |

The database and workflow rules came first so the React UI could use endpoints with verified behavior. Repository notes were assembled from the incremental commits and test transcripts after the core workflows. Optional applicant self-service, notifications, and configurable scoring were outside the time budget.
