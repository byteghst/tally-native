# Tally (native)

Native Android exam tracker: Kotlin, Jetpack Compose, Material 3 Expressive.
Offline-first, with its own Supabase project for accounts and data.

## Install

Open the [latest release](../../releases/latest) and install the APK. Every build installs over the previous one
(same signing key, higher version code each run). The app checks this repo for new builds in the background, sends a notification, and downloads and installs them itself.

## What is in it

- Sign in / create account (Supabase auth)
- Home with a live countdown to the next exam, a live countdown to the next deadline (with Done and +1 day in one tap), averages and recent results
- Exams: daily, weekly, monthly, with MCQ and written marks, negative marking, manual override, rank
- Scoring templates, deadlines, calendar (weeks start on Saturday), insights with a score trend chart
- Offline-first: every change is saved on the device first and synced in order when online
- Light, dark, Material You and custom accent colors (pick a swatch, sliders or a hex code); fonts are Bricolage Grotesque (headings), Figtree (text) and Tiro Bangla (Bangla)

## Build

GitHub Actions builds on every push to `main` and publishes a release named `build-<run number>`.
Failed builds publish a `build-error` pre-release containing the compiler errors.
The `Cleanup` workflow keeps the newest 5 build releases and 10 finished runs.

Required repository secrets (Settings > Secrets and variables > Actions):

- `KEYSTORE_BASE64`: the signing keystore, base64 encoded
- `KEYSTORE_PASSWORD`: its password (alias is `tally`)

Fonts are downloaded by CI (`scripts/fetch-fonts.sh`), so they are not stored in the repo.

## Backend

The database schema is in the Tally Native Supabase project's migration history. The web app keeps the old project.
