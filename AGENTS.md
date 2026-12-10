# Handoff notes for the next agent

Owner: Rafsan (byteghst). Phone only, no local tools. Commits go straight to `main`. He only merges/approves;
finish features end to end. Builds happen in GitHub Actions; read failures from the `build-error` release.

## Repo quirks (read first)

- **SHA-256 repository.** Commit ids are 64 characters. `actions/checkout` only supports SHA-1, so `build.yml` does a
  manual `git init --object-format=sha256` + authenticated `git fetch --depth=1` instead. Never put `actions/checkout` back.
- **GitHub connector limits.** `push_files` works (it uses the trees API), but `get_file_contents` fails on file paths
  ("malformed Git blob SHA") and the connector cannot write `.github/workflows`. Workflow edits need a fine-grained
  token with Contents + Workflows + Secrets write on this repo, called through the GitHub REST API from the sandbox.
  Do not store that token anywhere.
- **Kotlin trap:** never declare `fun setX(...)` next to a `var x` in the same class (JVM "Platform declaration clash").
  Use another name (`applyPalette`, not `setPalette`). `setTheme` is fine because its property is `themeMode`.
- The log line "Unable to strip libandroidx.graphics.path.so" is a harmless warning.

## Stack

- Kotlin + Compose, Material 3 Expressive (`material3:1.5.0-rc01`), AGP 9.2.0, Kotlin 2.3.10, Gradle 9.4.1, compileSdk 37.
  Same toolchain as the PermLens repo, which is known to build in CI.
- No third-party libraries: Supabase is called over HTTPS with `HttpURLConnection` + `org.json` (`Api.kt`).
- `Store.kt` is the single source of truth: observable lists, device cache (JSON files) and an ordered outbox.
- Package/applicationId `dev.byteghst.tally`. versionCode = 10000 + CI run number.
- Fonts are fetched at build time (`scripts/fetch-fonts.sh`) into `res/font`; they are git-ignored.
- Signing: repo secrets `KEYSTORE_BASE64` + `KEYSTORE_PASSWORD` (alias `tally`). A brand-new key made for this app.

## Status

Done: auth, exams CRUD + scoring, templates, deadlines, calendar, insights chart, settings hub, offline outbox, update
check, exam/deadline reminders (`Notif.kt`), and the prayer feature (below).

Not ported yet from the web app: daily-quote push (FCM + edge function), monthly PDF report, share cards, import of
old data.

### Prayer feature (latest change)

- **Times are calculated on the phone** in `PrayerCalc.kt` (pure Kotlin, no Android imports). It is a port of the
  `adhan` package the web app uses and was checked against the real package: identical to the millisecond on 246
  day/district samples. Same set-up as the web app (`src/lib/prayer/times.ts`): Karachi method (Fajr/Isha 18 degrees,
  built-in +1 min on Dhuhr), Hanafi Asr, minute rounding, then Islamic Foundation Bangladesh rules (+3 min on Fajr,
  Dhuhr and Maghrib; prohibited: 24 min after sunrise, 6 min before Dhuhr, 24 min before sunset). Default district Dhaka;
  the 64 districts are the web app's list. Everything is calculated in `Asia/Dhaka` (`PrayerZone`), not the device zone.
- **Tracker**: `Store.prayerDays` (date to prayer ids), `Store.togglePrayer`, cache file `prayer_log.json`, pulled by
  `refreshAll` (last 60 days, `PRAYER_HISTORY_DAYS`). Offline writes use the outbox: `upsert` (body has `user_id`,
  `prayed_on`, `prayer`) and `delete` (filter `prayed_on=eq.<date>&prayer=eq.<id>`) on table `prayer_log`. Between
  midnight and Fajr the running Isha belongs to the previous date.
- **UI** (`Prayer.kt`): `PrayerCard` on Home (live countdown, next/active prayer, five tick circles), `PrayerScreen`
  (`Route.PrayerTimes`: hero, prohibited-time alert, today list, 7-day grid, prohibited times, district picker).
  `PrayerPrefs` (SharedPreferences `tally_prayer`) holds the district and the three reminder switches.
- **Reminders**: `PrayerPlan.plan` schedules 7 days ahead; `Reminders.sync` adds them to the normal alarm set (cap raised
  to 300) and `Notifier.reminder` (new optional `body`) dedupes them. Kinds: `prayer` (starts), `prayer-end` (10 min
  left, skipped if already ticked), `prohibited`. New channels `tally_prayer` and `tally_prohibited`. Toggles live in
  `SettingsHub`. Alarms are re-planned on every data/pref change and app start, so the window only stays full if the app
  is opened at least once a week.
- Removed the dead `SettingsScreen()` from `Screens.kt` (replaced by `SettingsHub`).
- Not done: prayer widget on the lock screen, tapping a prayer notification does not deep-link to the prayer screen.

## Rules

- Never change the signing key or applicationId: it would break installing over the previous build.
- Keep animations spring based (`Motion`), play entrance animations once, and avoid per-frame state in lists.
- Material icons: only `material-icons-core` is a dependency; draw anything else on a Canvas.

## Brand, logo and splash (added with the UI polish pass)

- The mark is four white bars and one orange (#FF5016) slash on black. One tight viewport (x 247-1007, y 315-927 of the 1254 reference canvas, so 760 x 612 units) is used everywhere.
- Source of truth for every logo drawable and the PNG fallbacks is `tools/gen_assets.py` (needs `shapely` and `pillow`). Re-run it instead of hand-editing `ic_launcher_*`, `ic_stat_tally`, `ic_notif_large`, `ic_splash_logo`, `vd_splash_logo`, `avd_splash` or the `mipmap-*` PNGs. `branding/play-store-512.png` is the Play asset.
- In Compose use `TallyLogo(size, animated, tint)` (Logo.kt). `tint = null` is brand colours; any tint is a flat silhouette. It skips animation when the system animator duration scale is 0 (`rememberAnimationsEnabled()`).
- Splash: `androidx.core:core-splashscreen`; `Theme.Tally.Starting` is on the launcher activity. Android 12+ plays `avd_splash`; older versions show the static `ic_splash_logo`. The exit animation is in `MainActivity.onCreate`.
- Spacing and radii come from `Space` and `Radius` in Ui.kt. Loading placeholders are `SkeletonBlock`/`SkeletonRows`; pull to refresh is `TallyRefreshBox`.
- Never put the GitHub token used for pushing into the repo or into memory.
