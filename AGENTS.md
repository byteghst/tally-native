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
- Bangla is Tiro Bangla everywhere, via the custom fallback in `Fonts.kt` (Compose and canvas/PDF). The daily quote
  uses the same fonts. Don't set `Paint.fontVariationSettings` on those typefaces; it drops the fallback.
- Signing: repo secrets `KEYSTORE_BASE64` + `KEYSTORE_PASSWORD` (alias `tally`). A brand-new key made for this app.

## Status

Done: auth, exams CRUD + scoring, templates, deadlines, calendar, insights chart, settings hub, offline outbox, update
check, exam/deadline reminders (`Notif.kt`), the prayer feature, the Home deadline card with live countdown, interactive
Deadlines filters/actions and custom accent colors (all below).

Not ported yet from the web app: import of old data. Share cards: done (below).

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

### Deadlines and Calendar polish pass

- Deadline UI now lives in `Deadlines.kt` (row, `DeadlinesScreen`, `DeadlineEditScreen`); the calendar lives in `Calendar.kt`
  (`CalendarScreen`). Both were removed from `Editors.kt` / `Screens.kt`.
- `Models.kt` has the shared due logic: `DueBucket`, `Deadline.bucket(now)`, `isOverdue(now)`, `dueText(now)`. A deadline
  without a time is still due at 23:59 (`dueAt()`). `minuteClock()` (Deadlines.kt) ticks once a minute for overdue state.
- Deadlines screen: summary card (next due + live `Countdown`, animated Overdue/Today/Next 7 days/Done counts), sticky
  sections (Overdue, Today, Tomorrow, This week, Later, Done collapsed by default), filter chips (All/Open/High priority/
  categories), swipe right to complete or reopen and left to delete with an Undo snackbar, tick then strike-through then the
  row moves into Done. `DeadlineRow` is shared with Home and the calendar; its TalkBack actions are "Mark as done" and "Delete".
- Calendar: `HorizontalPager` over 250 years of months (always six rows so the height never jumps), one `Map<date, DayInfo>`
  built per data change/minute (no per-cell scans), up to 3 markers per day (overdue, high priority, exam, deadline) plus
  "+N", ring for today that stays visible when selected, legend, "Today" pill only when away from the current month,
  selected-day panel, "Add deadline on this day", and an Upcoming agenda (next 7 days). Selected date is `rememberSaveable`;
  swiping keeps the day number (clamped) in the new month.
- `Route.DeadlineEdit(id, date = null)`: `date` pre-fills the due date of a new deadline. The editor has quick date chips,
  quick time chips (No time, 9 AM ...), a clear-time x, a priority picker coloured by tone, and category chips.
- Reminders needed no change: `TallyApp` re-plans alarms from `Store.deadlines`, so complete, reopen, edit and delete
  reschedule or cancel on their own.

### Home deadline card, interactive Deadlines, custom accent (latest change)

Written without a compiler on hand (phone-only workflow): the first CI run is the real check. If it fails, read the
`build-error` release. Everything below was cross-checked by grep against every call site.

- **Home** (`Screens.kt` + `HomeDeadlineCard` in `Deadlines.kt`): new `deadline` item between the next-exam card and the
  prayer card. Shows the featured deadline (`featuredDeadline`: next one still ahead, else the most overdue) with a live
  per-second `Countdown` (new optional `zero` parameter, "Due now" instead of "Started"), plus Done and +1 day in one tap
  (toast, no undo on Home). Tappable pills under it (N overdue / N today / N next 7 days / All deadlines) open the
  Deadlines screen already filtered. The "Due soon" list under it is now sorted by due date (`dueSoonList`) and skips the
  featured deadline; Home uses `minuteClock()` so overdue state is live. Home hero uses `primaryContainer` so it does not
  look like a second "next exam" card.
- **Deadlines screen** (`Deadlines.kt`): the four summary tiles are now filters (`CountTile` with `selected`/`onClick`,
  filter keys `b:overdue`, `b:today`, `b:soon`, `b:done` in `BUCKET_FILTERS`). Tap a tile again, or the closable chip that
  appears, to clear. `b:done` auto-expands the Done section. The hero is the shared public `DeadlineHero` (also used by
  Home) with two actions: Done (uses the existing animated complete + Undo flow) and +1 day / Tomorrow
  (`Deadline.movedOneDay`: overdue ones move to tomorrow so they are not instantly overdue again; has Undo).
- **Routing**: `Route.Deadlines` changed from `data object` to `data class Deadlines(val focus: String? = null)`.
  Every call site is now `Route.Deadlines()` (Screens, SettingsHub, Calendar, Deadlines) and `MainActivity` maps
  `is Route.Deadlines -> DeadlinesScreen(r.focus)`. Do not reintroduce the bare object form.
- **Custom theme colors** (`Accent.kt`, new): `Store.palette == 2` is "Custom". `Store.accent` (ARGB int, default brand
  orange `DEFAULT_ACCENT`) is saved in `tally_settings` as `accent`; `Store.applyAccent` (not `setAccent`: JVM clash).
  `accentScheme(base, accent, dark)` keeps the Tally black/white surfaces and replaces only primary, onPrimary,
  primaryContainer, onPrimaryContainer, inversePrimary and surfaceTint, using HSV maths (no library). The accent is
  darkened (light mode) or lightened (dark mode) until its luminance is readable, and on-colors are picked by contrast.
  `TallyTheme` (Ui.kt) builds it with `remember(dark, accent)`. Settings > Appearance > Colors is now
  Tally / Material You / Custom; Custom reveals `AccentPicker` (10 swatches, hue/saturation/brightness sliders that
  apply when released, hex box). The accent is device-local: it is not synced to the cloud settings or the web app.
- **Calendar interactivity** (`Calendar.kt` only): (1) `NextUpCard` on top, a live `Countdown` to the soonest upcoming exam or
  open deadline (`findNextUp`); tapping it selects that day. (2) Long-press a day (`combinedClickable` in `DayCell`) opens
  `Route.DeadlineEdit(null, iso)` with a long-press haptic. (3) The legend is now `LegendFilters`: tap Exam / Deadline /
  Overdue / High priority to hide or show it; the state is an Int bit mask over `Mark.ordinal` (`rememberSaveable`) passed
  into `buildDayIndex(..., hidden)`, so the dots, the day list, the month summary and the 7-day agenda all follow it.
  `markOf` decides a deadline's group (done counts as Deadline). (4) Tap the month title for `MonthJumpDialog` (year
  arrows + 12 months + Today). (5) Prev/next day arrows in `DayPanel`; a `LaunchedEffect(sel)` scrolls the pager when the
  selected day is in another month (it is a no-op when a swipe already moved the pager, so it cannot loop with the
  existing `settledPage` effect). The next-up card ignores the legend filters on purpose.
- **Update popup** (`UpdateDialog.kt`, new): `UpdateDialog()` is called once from `Main()` in `MainActivity.kt` and shows a
  full dialog (accent gradient header, pulsing brand tile, version pill, "What's new" text, Update now / Maybe later) when
  `Store.update` is newer than `Store.updateDismissed`. "Maybe later" (or back / tap outside) saves the build number in
  `tally_settings` as `update_dismissed` via `Store.dismissUpdate`, so it asks again only for a newer build; a manual
  "Check for updates" in Settings clears that. "Update now" opens the APK link and hides the popup until next launch.
  `fetchUpdate` (Update.kt) now also does one best-effort `Api.latestRelease()` call on the fast redirect path to fill
  `UpdateInfo.notes` (the release body is the build's commit subject); the popup works with empty notes.
- Not done: no unit tests; the accent is not synced across devices; Home Done/+1 day have no Undo.

### Settings page declutter (`SettingsHub.kt` only)

Written without a compiler: if CI fails, read the `build-error` release. Only `SettingsHub.kt` changed (plus this note).

- Eleven labelled sections became five: **Profile** (name, default exam type), **Appearance** (theme, colors, accent picker),
  **Reminders**, **More**, then Sign out. All settings, prefs and store calls are unchanged; only layout moved.
- **Reminders** is one panel split by `TallyDivider` into Exams / Deadlines / Prayer groups (`GroupTitle`). It opens with a
  health block: one "Reminders are on" line when notifications, exact alarms and battery are fine, otherwise only the rows
  that need fixing (with the same Allow / Fix actions). The Firebase row shows only when `Push.status` is an error; "Not
  configured" and "Ready" are no longer shown because there is nothing to do. The two test buttons are now one "Test" row
  (Notify me, plus Test push only when `Push.status == "Ready"`).
- **More** holds Scoring templates, Sync (status line + Sync now) and About Tally (version, "Build N available" note) as
  `NavRow`s. The About screen still has Check for updates and Download; the update popup is untouched.
- Removed as duplicates: the "Deadlines" button (reachable from Home and Calendar), "Open prayer times" (Home prayer card),
  and the App panel's version / download / check buttons (they live on About).

### Full-screen prayer popup (`PrayerAlert.kt`)

- `PrayerAlertActivity` (Bangla, sky gradient per prayer, live countdown, "prayed" tick) opens at each prayer start and at the
  10-minute warning. `Notifier.reminder` handles `prayer` / `prayer-end` (alarm or push) and `popup-test` (Settings button).
- Locked or screen off: notification full-screen intent (`USE_FULL_SCREEN_INTENT`). Phone in use: the receiver starts the
  activity, which Android allows only with `SYSTEM_ALERT_WINDOW`; Settings > Reminders > Prayer asks for both.
- Phone in use: a `TYPE_APPLICATION_OVERLAY` Compose window, because many phones block background activity starts.
- Popup alarms use `setAlarmClock` (never deferred by Doze) and `FLAG_RECEIVER_FOREGROUND`; `Reminders.sync` re-plans
  prayers from 5 minutes back so a due alarm is not cancelled before delivery (`Notifier.firstTime` dedupes).
- Settings shows the last popup's delay and whether it opened (`PrayerAlert.lastReport`): ask the owner for that line first.
- `PrayerPrefs.popup` (default on) also keeps the start alarms planned when "When a prayer begins" is off.

### Popup alarm sound and Settings pages

- `PopupSound.kt`: the alarm that rings with `PrayerAlertActivity` / the overlay (start and 10-minute popups, and the
  test). Alarm stream, so it sounds on silent. Built-in tones (Noor, Dawn, Droplets) are synthesised to
  `filesDir/tones`; user files are copied to `filesDir/sounds`; prefs `tally_sound`. Device-local, not synced.
- Popups that ring post on the silent channel `tally_prayer_popup`; if the popup has not appeared after 4 s the tone
  plays once from the receiver. "No alarm" keeps the old `tally_prayer` channel sound.
- Settings is now a menu (`SettingsHub`) with one page per group (`Route.SettingsPage`, `SettingsSection`). This
  replaces the single long page described under "Settings page declutter".
- Written without a compiler: if CI fails, read the `build-error` release.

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

## Monthly PDF reports

- `Report.kt` draws the PDFs on-device with `android.graphics.pdf.PdfDocument` (A4, no server) and saves them to
  `Downloads/Tally/` through MediaStore (no storage permission, no FileProvider; Open/Share use the MediaStore uri).
  `ReportUi.kt` has `ReportButton(kind)`, the top-bar action on every analysis screen (Insights = `ReportKind.Exams`,
  Prayer = `ReportKind.Prayers`); its dialog picks the month (last 12, months without data are disabled), the version
  (Colorful / B&W print / Both) and can switch to the Full monthly report (all analyses in one PDF).
- Any new analysis screen must add `actions = { ReportButton(...) }` and a section in `Report.build`.
- The prayer log only holds `PRAYER_HISTORY_DAYS` (60) days and today is not counted, so older months cannot be reported.
- Fonts: the report uses Technor if `app/src/main/assets/fonts/technor_regular.ttf` (and `technor_bold.ttf`) exist,
  otherwise Figtree. The Technor files are bundled in that folder.
- The report layout follows the owner's rule for monthly analysis reports (Technor font, "Tally." wordmark without the
  logo icon, colourful + black-and-white versions). It was written without the original September 2026 PDF in hand,
  so compare it with that template and adjust spacing/section order if needed.
- Written without a compiler: if CI fails, read the `build-error` release.

## Share cards

- `ShareCards.kt` draws 1080 x 1350 PNG cards with `android.graphics` (same idea as `Report.kt`), always in the dark brand
  look: logo + "Tally." wordmark, orange glow, Figtree text and Bricolage Grotesque numbers (`CardFonts`, `'wght'` axis).
  - Exam trend card (`trendJob`/`examTrend`), modelled on the upgraded web app's card (`drawExamTrendCard.ts`): title +
    date range, stat row LATEST / HIGHEST / LOWEST / AVERAGE, change vs earlier average + accuracy chip, then EVERY
    exam plotted with straight segments and a ring dot each (dot size follows point spacing); the first highest and
    lowest get big green/rose rings with "High x%" (always above) / "Low x%" (below) tags; up to 6 date ticks. Uses the Insights type filter.
  - Deadline card (`deadlineJob`/`deadline`): category/priority pill, "DUE IN" / "OVERDUE" / "DONE" with a snapshot
    countdown, title (3 lines max), due line, and date dots (`drawDateDots`): a 7-wide grid of day circles from today
    to the due day (or due day to today when overdue); today white, due day orange/rose, earliest days fold into "+N".
- `ShareUi.kt`: `ShareCardButton(description) { ShareJob? }` (top-bar icon) and `ShareCardDialog(job)` (renders on
  `Dispatchers.Default`, preview, Share / Save / Close). Share writes to `cache/share/` (old cards deleted) and uses the
  new `FileProvider` (authority `${applicationId}.share`, `res/xml/share_paths.xml`). Save goes to `Pictures/Tally` via
  MediaStore (no permission).
- Entry points: Insights top bar, third "Share" action on `DeadlineHero` (so Deadlines screen and Home), deadline editor
  top bar (existing deadlines only).
- Written without a compiler: if CI fails, read the `build-error` release.

## Ranks removed (owner's request)

- Rank and participants are gone from the whole app and from the database: the `Exam` fields, JSON, editor, detail,
  Insights tile, PDF report and share card no longer have them, and `exams.rank` / `exams.participants` were dropped in
  Supabase (migration `drop_exam_rank_participants`). `Store.withoutDroppedColumns` strips those two keys from queued
  `exams` upserts written by older builds, so the server does not reject them. Do not reintroduce rank.

## Daily page (daily quotes)

- Table `daily_quotes`; users read only `status = 'sent'`. The client also filters on it (admins can read all rows).
- `dispatch-notifications` (deployed in Supabase, source not in this repo) goes scheduled > sending > sent. Its failure
  paths set `failed`; the trigger `quote_failed_to_sent` (migration `quotes_always_become_sent`) turns that into `sent`,
  so a failed or 12h-late push still shows in the app.
- `Quotes.kt` (data, `quotes.json` cache, style and seen prefs, notification intent), `QuoteCard.kt` (1080x1350 PNG,
  brand fonts, logo and colours only, never the custom accent; styles Ink/Paper/Orange), `QuoteUi.kt` (Home card, full screen, archive).
- Quotes publish automatically (migration `automatic_daily_quote`): pg_cron job `publish-daily-quote` (01:00 UTC, 7 AM
  Dhaka) calls `publish_daily_quote()`, which moves one row from `quote_pool` into `daily_quotes`. Unused rows go first,
  then the least recently shown. There is no admin posting step; do not build one.
- The owner approves any quote that does not contradict religious beliefs. Add quotes to `quote_pool` only with a
  checkable source. Never add an invented quote or author.
- The notification tap opens `Route.Quote` through the `type` / `quoteId` intent extras (`launchMode=singleTop`).

- Cleanup pending: `QuoteFont` (Ui.kt) and the Hind Siliguri downloads (scripts/fetch-fonts.sh) are now unused.

## Own alarm sounds and in-app updates

- The app ships no alarm sounds (owner's request). `PopupSound.kt` offers only the user's files and "No alarm"
  (the default). Do not add built-in tones back.
- `Updater.kt`: downloads the release APK to `cache/updates`, checks package and versionCode, installs through
  `PackageInstaller` (needs "Install unknown apps" once). `UpdateJob` checks every 6 hours and notifies once per build
  on channel `tally_updates`. No browser is involved; keep it that way.
- Written without a compiler: if CI fails, read the `build-error` release.
