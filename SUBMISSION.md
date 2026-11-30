# Submission

## Links

- **GitHub repository** Pending public repository URL.
- **Live application** Pending deployment and sign-in smoke test.

## Notes for the reviewer

The demo profile seeds 16 synthetic applications, including an overdue assignment, a declared conflict, a decision-ready application, and historical decisions. Start with **Open Door Legal Aid** as the program officer or **My assignments** as the reviewer. If hosted on Render Free, a cold start can take about a minute. [Render free service limits](https://render.com/docs/free)

## Demo credentials

| Role | Email | Password |
| --- | --- | --- |
| Program officer | `officer@demo.example` | Pending hosted demo passphrase |
| Reviewer | `reviewer@demo.example` | Pending hosted demo passphrase |

## Stack

| Layer | What was used | Why |
| --- | --- | --- |
| Frontend | React and Vite | A small browser UI with a local proxy for API calls. |
| Backend | Spring Boot, Spring Security, and JdbcClient | Server-side roles, sessions, and explicit transactional SQL. |
| Database | PostgreSQL and Flyway | Exact numeric values, constraints, row locks, and versioned migrations. |
| Hosting | Docker packaging for Render and Neon | React and API share an origin, while PostgreSQL keeps data across app restarts. Public deployment is pending. |

## Goal checklist

| # | Goal | Status | Notes |
| --- | --- | --- | --- |
| 1 | Accounts and roles | Done locally | Both roles signed in, refresh preserved the session, and unauthorized officer actions returned 403. |
| 2 | Grant applications | Done locally | Create, edit, archive, and restore. PostgreSQL preserved the exact decimal amount. |
| 3 | Review scores | Done locally | Partial drafts reload, completed scores are read-only, and conflict declarations withdraw the assignment. |
| 4 | Status lifecycle | Done locally | One completed review produced 409. Three independent reviews allowed the decision. |
| 5 | Reviewer assignment | Done locally | Five active assignments per reviewer, editable due dates, and removal guards. |
| 6 | Finding applications | Done locally | Role-scoped search, filters, sorting, and pagination. An empty page still returns the matching total. |
| 7 | Bulk assignment and CSV | Done locally | Tested both refusal reasons and separate CSV rows per criterion. |
| 8 | Dashboard | Done locally | Role-scoped totals, status and round counts, and eight calendar weeks of decisions. |
| 9 | Immutable timeline | Done locally | Creation, assignments, transitions, and comments are recorded. PostgreSQL blocks changes to the history. |
| 10 | Overdue alerts | Done locally | Tested dismissal, rescheduling back to the original date, and refusal of a stale dismissal. |

## How much time did you actually spend?

Approximately 11 hours of active work through local implementation and verification. I started from scratch with Spring Initializr and PostgreSQL, then continued the same repository through the API, React screens, and demo checks. I will update the total after the hosted smoke test. [Build plan](docs/plan.md)

## What would you do next, with another 12 hours?

Automate both browser role walkthroughs and add concurrent assignment and decision tests against PostgreSQL. Then profile the list and bulk endpoints with realistic large rounds.

## What are you least happy with in this codebase, and why?

Some SQL and workflow orchestration are still in controllers. The same eligibility rules are reused for bulk and single assignments, but extracting a transaction-focused service would give the rules a cleaner test boundary as the app grows.
