# CLAUDE.md

## Project
Budget tracker web app: set target budgets per category, record income and expenses, see a monthly dashboard with target vs. actual. Started in October 2026 as a small MVP (about 8 hours of work); it is now being prepared for real use by several people (first privately among friends, maybe public later), with user accounts, shared expenses and an investment part. The source of truth for behavior is `docs/spezifikation.md` (rules R1–R33 and, from AP 27, P1–P11 in section 19, which replace several R rules; user stories US1–US53, work packages in sections 13, 14, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32 and 33, operations in section 15; from AP 38 rules R47–R54 in section 27 for booking kinds, Sparen and pots; from AP 39 rules R55–R70 in section 28 for the wealth part, which replace R19–R22; from AP 40 rules R71–R86 in section 29 for the page Sparen, the precision and the setup of the wealth part, with their own binding mockup "Sparen und Einrichtung"; from AP 41 rules R87–R97 in section 30 for saving goals and reserves, which replace the pots of R51–R54; from AP 42 rules R98–R111 in section 31 for the accounts with forecast and optional saving goals, which replace parts of section 30; from AP 43 rules R112–R118 in section 32 for the accounts by bank, the Rückblick as a sum and the savings plans in the setup; rules R119–R123 in section 33 for the setup, its settings and small points of the wealth part). For the look and use of the wealth part the clickable mockup "Vermögen im Budget-Tracker" is binding). Read the relevant section before every task.

## Stack
- Backend: Java 21, Spring Boot 4.x, Maven, Spring Web, Spring Data JPA, Spring Security, Flyway, PostgreSQL (production), H2 (tests and local dev), Bean Validation, springdoc-openapi, JUnit 5, AssertJ, MockMvc
- Frontend: Vite, React, TypeScript (strict), TanStack Query, Recharts, Vitest, Testing Library, ESLint
- CI: GitHub Actions, Dependabot
- Operations: Docker image (`Dockerfile`), `docker-compose.yml` with PostgreSQL and optional Caddy, Spring Boot Actuator health (see `docs/betrieb.md`)
- Layout: `/backend`, `/frontend`, `/docs`, `/scripts`, `.github/workflows`

## Commands
- Backend: `cd backend && ./mvnw -B verify` (build and tests), `./mvnw spring-boot:run` (profile `dev`, empty), `./mvnw spring-boot:run -Dspring-boot.run.profiles=sample` (sample data), `scripts/reset-db.sh dev|sample`
- Frontend: `cd frontend && npm ci && npm run lint && npm test && npm run build`, `npm run dev`
- Docker: `scripts/update.sh [--no-https]` (backup, pull, build with the commit) or `docker compose up -d --build` (values from `.env`, template `.env.example`), `scripts/backup.sh`, `scripts/restore.sh <dump>`; test environment in a second clone (`.env` from `.env.test.example`): `scripts/test-update.sh <branch>`, `scripts/test-copy.sh` (update.sh and backup.sh refuse to run there)

## Language
- UI text: German
- Code, identifiers, comments, tests, commit messages, PR titles: English

## Architecture rules
- Layers: controller → service → repository. Controllers contain no business logic.
- All calculations live in plain classes without Spring dependencies. From AP 27 (section 19): `PlanCalculator` (monthly share, plan per category, groups, not planned, saving rate, P2–P4, P9), `TermSchedule` (terms of a planned item with week or month rhythm and next working day, P5), `Fulfillment` (which booking fulfils which term, term status, fix/variable, P5), `DashboardCalculator` (only real bookings, P1, plan per category P3, R5–R9), `ReserveCalculator` (reserve pots per rare item, P8), `AccountBalance` (P11, from 27h also the lower limit P12), `MonthClosing` (P10), `PriceChange` (P13, from 27h), `TermChange` (from which month another day or rhythm applies, P14). From AP 37 (section 26): `EvaluationCalculator` (Rückblick, Plan und Ist, insights and categories of the Auswertung, R43, R44, R46), `SpendingCalculator` (variable expenses, R45) and `PlanYear` (plan per year and the next 12 months, R42). From AP 38 (section 27): `SavingFlow` (saving amount of a transfer and its preselection, R49) and `ReserveRates` (automatic rates into a reserve, R52). From AP 41 (section 30): `PotCalculator` (stand, history and payments of saving goals and reserves, R88, R89), which replaces `ReserveRates`; the app never books anything for them. From AP 42 (section 31): `AccountForecast` (end of the month, what is free and the first shortage of an account, R100–R103) and `SavingGoalNeed` (what a goal needs per month, R98). Before AP 27: from AP 19c `IncomeAverage` (average and minimum income before a month, R23, used by both), from AP 19f `FixedCosts` (monthly share of recurring expenses per category, R25), from AP 26 `CategorySuggester` (category suggestion from the user's history, R29), `OccurrenceMatcher` (which occurrence a booking replaces, R28) and the bank import in plain classes (bank profiles that read a file into the normalized `BankTransaction` with ISO 20022 fields, fingerprint, transfer and duplicate detection, R27, R30, decision 46; `SeriesDetector` for monthly series, R31); later `SplitCalculator` (R17), `BalanceCalculator` (R18) and `InvestmentProjection` (R19, R20). Implement the rules exactly as written in the spec.
- From AP 28 (section 20): a category may have one parent category (one level, R32). Until a later work package, every calculation treats a subcategory as its parent (the calculation category); subcategories never show as own rows in overview, planning or evaluation. The bank category matching of the import (R33) lives in the plain class `BankCategoryMatcher`.
- Amounts carry their sign: positive is income, negative is expense (R11). Categories have no type. For a shared expense the amount is the user's own share (R16).
- From AP 26: every transaction and series belongs to a bank account (R26). A transfer between own accounts has no category and counts in no calculation (R27); every calculation must leave transfers out. From AP 27: planned items and their terms never count as actuals (P1); only bookings do. An expense that fulfils a term is fix (P5).
- Money is `BigDecimal` (scale 2, `RoundingMode.HALF_UP`). Never use `double` or `float` for money.
- Expose DTOs (Java records), never JPA entities.
- Errors as RFC 7807 `ProblemDetail`; validate input with Bean Validation.
- From AP 18: every entity belongs to a user (`owner`) and every query is scoped to the signed-in user (R15). Another user's resource in the URL is 404, a reference to it in the body is 400. Never take a user id from the request.
- From AP 17: the schema comes only from Flyway migrations. Never change a migration that is merged.
- Frontend: no business rules, only display and formatting (`Intl.NumberFormat('de-DE')`). API calls only in `src/api/`. The backend only knows euro; the percent input of the planning page is gone from AP 27 (decision 49).
- From AP 19b: build screens from the shared building blocks in `src/components/ui/` and the CSS variables for colors and spacing (light and dark mode); no UI library. Blue for actions and "within budget", orange as the warning color, petrol for income, green for saving and reserves (from AP 27; a reserve row on the overview is grey like a transfer, decision 59), red only for errors and delete. Icons are inline SVG. Every page has its own address (hash routing). Charts (Recharts) take their text, tooltip, axis and grid colors from the one chart rule in `index.css`; never style a tooltip or label per chart, series colors belong on the marks only.
- UX: the app must be usable without any explanation. Clear labels, sensible defaults, the layout and familiar icons carry the meaning, not text. Keep UI text short: no help paragraphs, no multi-sentence hints, no long descriptions in dialogs or empty states. If a screen seems to need an explanation, change the screen instead of adding text. Use terms consistently: one thing has one name everywhere (pages, buttons, dialogs, messages, changelog, spec), and the same word never names two different things; reuse the term the app already uses before inventing a new one. This also holds for specs and mockups.
- Keep it simple. No extra layers, patterns or dependencies unless the spec needs them.

## Workflow
1. One branch per feature: `feat/<short-name>`. Never commit to `main`.
2. Plan first (plan mode), then implement. For the calculation classes, write the tests first.
3. Small commits in Conventional Commits style (`feat:`, `fix:`, `test:`, `docs:`, `chore:`).
4. Open a pull request with: goal, spec reference (e.g. US3), what was generated, what was changed by hand.

### Phases
The user decides, but is not on call. Work alternates between phases with the user and phases without:
1. **Absprache (with the user):** clarify the scope, for screens with a mockup. Ask all open questions in one block, each with a recommendation. Agree what may be merged without asking. The phase ends with the user's "Los".
2. **Arbeit (without the user):** build, review and fix without interruption. Decide small open points yourself and note them. If something really needs the user, set only that part aside and go on with the rest. Interrupt only for a risk of data loss, costs, security, or when nothing can go on.
3. **Abnahme (with the user):** one report with the result, screenshots, your own decisions, what was not checked, and all open questions in one block. The user tests and approves the merge.

### Roles
- **Lead session:** the only one that talks to the user. It cuts the packages, starts workers and reviewers, reports and cleans up. No further levels in between.
- **Worker:** an agent with one package, in its own worktree and branch.
- **Reviewer:** a fresh agent, never the one that built it. It checks every branch before the merge, in the code and in the running app with screenshots (desktop and 375 px, light and dark). It only reports and never fixes; the same reviewer checks the fixes.
- **Fixes:** small and clear ones by the lead session, larger ones by the worker.

### Merging
- A base branch is `main` or the branch of a larger subproject (e.g. `feat/vermoegenstracker`). Every branch is tested on its own before it is merged into it, and the base branch must work as a whole.
- Merge only with green CI and the user's OK: per pull request, or agreed beforehand in the Absprache. A merge into `main` always needs its own OK.
- After a merge, delete the branch on GitHub, the local branch and its worktree. Before that, look for files that exist only there (reports, mockups, `.env`, local databases) and ask if there are any.

## Definition of done
- Acceptance criteria of the user story are met
- Tests written and green, lint green, CI green
- No TODOs left without a note in the PR
- Every change users can see has a German line in `CHANGELOG.md`, in the section of the version that is not released yet; open a new section and raise the version (see `docs/betrieb.md`, "Version") when the top section is already released (tagged). A new section is titled `## <version> (unveröffentlicht)`; the pull request that releases it (the merge into `main` is the release) replaces that with the date, otherwise the action Release tag sets no tag. Every section splits its points into `### Neu` (new features) and `### Änderungen` (changes and fixes of what exists), in this order; a group without points is left out. Keep it short, nobody reads long lists: a point is `**Name:** one short sentence` with at most 120 characters, at most 8 points per group; say what the user can do now, not how it works, and put small fixes together in one point (`version.test.ts` checks length and number)

## Public repository: do not commit
- Real financial data, names, account details, secrets, `.env` files, local database files
- Production data, database dumps and backups
- Secrets belong in environment variables; only `.env.example` with placeholders is committed
- Seed and test data must be fictional (persons in fixtures are "Person A", "Person B")
