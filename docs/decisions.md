# Decisions

## Keep the React and Spring Boot stack

- **Choice** I chose React and Java with Spring Boot when ChatGPT asked what I was comfortable using. I generated the backend with Spring Initializr and built the database foundation with PostgreSQL and Flyway.
- **Alternative** Start a fresh repository when moving to the guided build and recreate the database foundation.
- **Reason** The initial repository already held my setup, Flyway SQL, and assignment trigger. Verifying that foundation locally gave me a concrete first milestone and let me build forward in the same Git history.

## Store grant amounts as exact decimals

- **Choice** Use PostgreSQL `NUMERIC(14,2)` and Java `BigDecimal`.
- **Alternative** Store requested amounts in a floating-point database column.
- **Reason** The assignment requires exact values. The create request enforces two fractional digits, and PostgreSQL can sort and aggregate the same numeric values.

## Keep assignments separate from reviews

- **Choice** Store reviewer, application, due date, and removal on an assignment, then associate the draft and completed review with that assignment.
- **Alternative** Create a review row as soon as a reviewer is assigned.
- **Reason** A pending reviewer may never have opened the form. Assignment capacity, due dates, and removal still apply. The one-review-per-reviewer-and-application rule then applies independently.

## Use a transaction per bulk assignment pair

- **Choice** Apply the same rule checks as single assignment using one transaction per pair.
- **Alternative** Use one transaction for the entire round.
- **Reason** A conflict or capacity refusal should produce a row in the report and leave earlier successful assignments in place. The reviewer row lock serializes competing capacity checks.

## Use a browser session with CSRF protection

- **Choice** Keep Spring Security's server-side session for React and send the CSRF header on writes.
- **Alternative** Store the demo password in frontend state and send HTTP Basic on each browser request.
- **Reason** The session lets a browser refresh without storing the password. Both the frontend and API stay on one origin, with a dev proxy providing the same request paths locally.

## Version the due date used for dismissals

- **Initial choice** Match a dismissal using the assignment ID and its due-date value, as reflected in the first schema.
- **Later reversed** In `279c3a8`, validity also became dependent on the due-date revision. Returning to the same date can start a new alert, so date equality alone could suppress it incorrectly.
- **Verification** A dismissal of revision 1 stayed hidden when the date was saved unchanged. Moving the date to the future and back revived the alert at revision 3. Submitting the old dismissal returned 409.
