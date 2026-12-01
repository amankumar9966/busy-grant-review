# AI prompts

I started this project from scratch with ChatGPT and carried the same React and Spring Boot repository through setup, implementation, and verification. The setup below is summarized from memory. Later sections include prompts and debugging inputs from the guided build.

## Start from an empty project

I began by uploading the assignment files to the ChatGPT and asking for help understanding the project. It asked which technologies I was comfortable with. I chose React for the frontend and Java with Spring Boot for the backend. ChatGPT pointed me to Spring Initializr, where I selected the backend dependencies and generated the initial project structure.

I then created the PostgreSQL database, configured Spring Boot's database connection, and started the Flyway schema. One of the rules I worked on was the trigger that stops a completed review's assignment from being rescheduled or removed.

## Continue the same project step by step

We then checked the Spring Boot configuration and migration, and I ran Flyway against PostgreSQL. Once startup worked locally, I committed the foundation as `cfcd5c6`. I shared local terminal and browser results throughout the build so we could check each change before I committed it.

## Learn the HTTP request path

> before doing this step, i want to know the meaning of "endpoint"

The explanation connected `GET /api/funding-rounds` to the Java controller, the SQL query, and the JSON response. I tested it with and without credentials and later applied the same request path to create and edit applications.

## Verify bulk assignment

> saved and restarted

This followed the bulk implementation. The AI supplied a PowerShell test block containing a curly apostrophe inside a single-quoted value. PowerShell treated the character as a closing quote and remained at the continuation prompt.

> showing me this

I attached the terminal output. The AI isolated the offending string, changed it to plain ASCII, and checked the revised script with the Windows PowerShell 5.1 parser. I reran it and got five successful assignments, one conflict refusal, and one workload refusal.

## Fix the Flyway migration setup

> why are you giving me this again to create?

I flagged that the AI was repeating the alert controller creation step. Inspection showed that I already had a partial controller, two files named `V2`, and the new SQL appended to `V1`. I queried the migration history and verified that only `V1` had been applied. We restored its committed content, moved the duplicate `V2` out of the migrations directory, finished the existing controller, and did a clean restart. I then verified alert resurfacing at revision 3 and rejection of the stale dismissal.

## Recover the React scaffold

> whats the issue

I pasted an npm error showing that it could not find the root `package.json`. An earlier instruction to remove Git's placeholder had also removed the now-empty `frontend` directory. I recreated the folder, scaffolded Vite from inside it, and verified the build and proxy before committing.

## Assemble the browser and demo

AI-assisted React patches supplied the session view, grant forms, workflows, and officer tools. I applied each patch, ran the app locally, verified officer and reviewer behavior, and committed the feature. The demo fixture patch was checked on empty PostgreSQL and checked again for repeat seeding.

## Diagnose hosted startup

> i am giving the complete log activity of render, so tell me what to correct so this time i dont get any error.

The log showed that the Docker image built and Spring Boot picked up Render's port. Startup stopped at Flyway when Neon rejected the database login. The advice was to check that the host, database role, and password belonged to the same Neon connection and update the Render environment. I corrected the connection settings and redeployed. The live readiness endpoint returned `ok`, both roles signed in, and the officer found three completed reviews on Open Door Legal Aid.

## Current status

The local workflows, React screens, and repeatable demo data passed their checks. The deployment package was committed as `953ac20`. The Git history is published on GitHub and the demo runs on Render with PostgreSQL on Neon. [GitHub](https://github.com/amankumar9966/busy-grant-review) · [Live demo](https://busy-grant-review.onrender.com/)
