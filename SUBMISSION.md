# Submission

## Links

- **GitHub repository** [busy-grant-review](https://github.com/amankumar9966/busy-grant-review)
- **Live application** [Grant Review demo](https://busy-grant-review.onrender.com/)

## Notes for the reviewer

The demo profile seeds 16 synthetic applications, including an overdue assignment, a declared conflict, a decision-ready application, and historical decisions. Start with **Open Door Legal Aid** as the program officer or **My assignments** as the reviewer. The app runs on Render Free, where the first request after idle time can take about a minute. The hosted readiness endpoint returned `ok`. Both demo roles signed in successfully, and the officer confirmed that Open Door Legal Aid had three completed reviews. [Render free service limits](https://render.com/docs/free)

## Demo credentials

| Role | Email | Password |
| --- | --- | --- |
| Program officer | `officer@demo.example` | `amankumar` |
| Reviewer | `reviewer@demo.example` | `amankumar` |

## Stack

| Layer | What was used | Why |
| --- | --- | --- |
| Frontend | React and Vite | A small browser UI with a local proxy for API calls. |
| Backend | Spring Boot, Spring Security, and JdbcClient | Server-side roles, sessions, and explicit transactional SQL. |
| Database | PostgreSQL and Flyway | Exact numeric values, constraints, row locks, and versioned migrations. |
| Hosting | Render Free with Docker and Neon Free PostgreSQL | React and the API share an origin. PostgreSQL persists data across application restarts. |

## Goal checklist

| # | Goal | Status | Notes |
| --- | --- | --- | --- |
| 1 | Accounts and roles | Done | Both roles signed in, refresh preserved the session, and unauthorized officer actions returned 403. |
| 2 | Grant applications | Done | Create, edit, archive, and restore. PostgreSQL preserved the exact decimal amount. |
| 3 | Review scores | Done | Partial drafts reload, completed scores are read-only, and conflict declarations withdraw the assignment. |
| 4 | Status lifecycle | Done | One completed review produced 409. Three independent reviews allowed the decision. |
| 5 | Reviewer assignment | Done | Five active assignments per reviewer, editable due dates, and removal guards. |
| 6 | Finding applications | Done | Role-scoped search, filters, sorting, and pagination. An empty page still returns the matching total. |
| 7 | Bulk assignment and CSV | Done | Tested both refusal reasons and separate CSV rows per criterion. |
| 8 | Dashboard | Done | Role-scoped totals, status and round counts, and eight calendar weeks of decisions. |
| 9 | Immutable timeline | Done | Creation, assignments, transitions, and comments are recorded. PostgreSQL blocks changes to the history. |
| 10 | Overdue alerts | Done | Tested dismissal, rescheduling back to the original date, and refusal of a stale dismissal. |

## How much time did you actually spend?

Approximately 12 hours of active work including deployment and the hosted checks. [Build plan](docs/plan.md)

## What would you do next, with another 12 hours?

Automate both browser role walkthroughs and add concurrent assignment and decision tests against PostgreSQL. Then profile the list and bulk endpoints with realistic large rounds.

## What are you least happy with in this codebase, and why?

Some SQL and workflow orchestration are still in controllers. The same eligibility rules are reused for bulk and single assignments, but extracting a transaction-focused service would give the rules a cleaner test boundary as the app grows.
