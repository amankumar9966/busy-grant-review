# Grant Review

[Open the live demo](https://busy-grant-review.onrender.com/)

A grant application workspace built with React, Spring Boot, and PostgreSQL. Program officers manage applications, assign reviewers, and record funding decisions. Reviewers see their assignments and can save drafts, complete reviews, and declare conflicts.

## Run locally

Use Java 21 or newer, Node.js 24, and PostgreSQL. Create a PostgreSQL database owned by an application role. The defaults are database `grant_review`, role `grant_app`, and port `5433`. Override the defaults with `DB_URL` and `DB_USERNAME` if your setup differs.

In a PowerShell terminal from the repository root:

```powershell
cd backend
$env:DB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'PostgreSQL password' -AsSecureString)).Password
$env:SPRING_PROFILES_ACTIVE = 'demo'
$env:DEMO_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Demo-only passphrase' -AsSecureString)).Password
.\mvnw.cmd spring-boot:run
```

In a second terminal from the repository root:

```powershell
cd frontend
npm.cmd ci
npm.cmd run dev
```

Open <http://localhost:5173>. Use `officer@demo.example` or `reviewer@demo.example` with the passphrase used when the demo accounts were first seeded. The other reviewers use `reviewer2@demo.example` and `reviewer3@demo.example`. Changing the seed passphrase later leaves existing account passwords in place.

## Demo walkthrough

- **Officer.** Open **Open Door Legal Aid**. Three completed reviews make it ready for a decision. Open **Harbor Food Collective** to see an overdue assignment and an application that still needs reviews.
- **Round tools.** Export completed reviews from **Neighborhood Futures Demo**. The CSV contains three criterion rows per completed review. Bulk assignment reports one outcome per application and reviewer pair.
- **Reviewer.** Sign in as the demo reviewer and open **My assignments**. On a fresh database, **Harbor Food Collective** contains a partial draft. Completed reviews and timeline comments are visible on the applications the reviewer can open.

The `demo` profile seeds synthetic data at startup. The fixture round, applications, reviews, and events commit together. Restarting with the profile preserves existing data.

## Deploy the demo

The root Dockerfile builds React and packages its static assets into the Spring Boot JAR. One HTTP service serves the page and API. The runnable container needs a PostgreSQL database whose role can apply Flyway migrations.

1. Create a **Neon Free** project and obtain the direct connection values for its database. Set the JDBC URL, username, and password separately. [Neon Free plan](https://neon.com/docs/introduction/plans) · [Java JDBC guide](https://neon.com/docs/guides/java)
2. Create a **Render Free Web Service** from your public GitHub repo with the **Docker** runtime. Use the repository root as the build context, `./Dockerfile` as the Dockerfile, and `/healthz` as the health check. Free services can take about a minute to wake after idle time. [Render Docker deployment](https://render.com/docs/docker) · [Render free service limits](https://render.com/docs/free)
3. Add these environment variables in the Render dashboard before deploying.

| Variable | Value |
| --- | --- |
| `DB_URL` | `jdbc:postgresql://<database-host>:5432/<database-name>?sslmode=require` |
| `DB_USERNAME` | Neon database role |
| `DB_PASSWORD` | Neon database password |
| `SPRING_PROFILES_ACTIVE` | `demo` |
| `DEMO_PASSWORD` | A dedicated passphrase for the hosted demo accounts |
| `SESSION_COOKIE_SECURE` | `true` |

Spring Boot reads the port supplied by the host. The browser uses the same origin for the React app, session cookie, and API. Keep database credentials in the host's environment settings.

## Verification and documentation

Run `npm.cmd run lint` and `npm.cmd run build` in `frontend`. The Spring context check requires the configured PostgreSQL database and can be run with `.\mvnw.cmd test` in `backend`. Exercise both demo roles before publishing a submission URL.

[Architecture](docs/architecture.md) · [Schema](docs/schema.md) · [Build plan](docs/plan.md) · [Decisions](docs/decisions.md) · [AI prompts](docs/ai-prompts.md) · [Submission](SUBMISSION.md)
