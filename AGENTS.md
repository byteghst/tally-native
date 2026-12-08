# Handoff notes for the next agent

Owner: Rafsan (byteghst). Phone only, no local tools. Commits go straight to `main`. He only merges/approves;
finish features end to end. Builds happen in GitHub Actions; read failures from the `build-error` release.
The GitHub connector cannot push `.github/workflows` files, so workflow edits must be pasted in by the owner.

## Stack

- Kotlin + Compose, Material 3 Expressive (`material3:1.5.0-rc01`), AGP 9.2.0, Kotlin 2.3.10, Gradle 9.4.1, compileSdk 37.
  Same toolchain as the PermLens repo, which is known to build in CI.
- No third-party libraries: Supabase is called over HTTPS with `HttpURLConnection` + `org.json` (`Api.kt`).
- `Store.kt` is the single source of truth: observable lists, device cache (JSON files) and an ordered outbox.
- Package/applicationId `dev.byteghst.tally`. versionCode = 10000 + CI run number.
- Fonts are fetched at build time (`scripts/fetch-fonts.sh`) into `res/font`; they are git-ignored.

## Status (round 1)

Done: auth, exams CRUD + scoring, templates, deadlines, calendar, insights chart, settings, offline outbox, update check.

Not ported yet from the web app: prayer times/tracker, daily-quote push (FCM + edge function), monthly PDF report,
share cards, exam reminders/notifications, import of old data. The schema for quotes, push tokens and the prayer log
already exists in the new Supabase project.

## Rules

- Never change the signing key or applicationId: it would break installing over the previous build.
- Keep animations spring based (`Motion`), play entrance animations once, and avoid per-frame state in lists.
- Material icons: only `material-icons-core` is a dependency; draw anything else on a Canvas.
