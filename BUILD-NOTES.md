# Muse Multi-Account — build notes

App: **Muse Multi-Account** (`com.musemultiaccount.app`, v1.0, minSdk 28, targetSdk 34).
One WebView per account, each in its own process (`:acc1`..`:acc5`, max 5 accounts)
with its own data directory via `WebView.setDataDirectorySuffix()`, so sessions
never log each other out. Account registry in SharedPreferences (main process).
User logs in himself inside the app; no credentials in code.

## Build (this VM)

Gradle does NOT work here (daemon starts, client connects, then "Could not
receive a message from the daemon" ~9 ms later; root cause unpinned — do not
retry the same path without a new idea). The working build is manual:

    python3 tools/build_manual.py

Pipeline: aapt2 compile → aapt2 link → javac R.java → kotlinc → jar program
classes → strip MethodParameters → d8 → zipalign → apksigner (debug keystore).
Output: `app-debug.apk` (verified: apksigner verify OK, 6 dex files, ~5.9 MB).

## Gotchas fixed

- `sdkmanager` cannot use the authenticated egress proxy (Java HttpURLConnection);
  SDK packages were installed manually via curl from repository2-1.xml URLs.
  Proxy credentials must be parsed fresh from env per command, never written
  to files. SDK at `~/workspace/android-sdk/` (platforms/android-34,
  build-tools/34.0.0, cmdline-tools, kotlin/kotlinc 1.9.24, gradle/gradle-8.7).
- aapt2 link needs a `package` attribute in the manifest.
- Dependency resolver (`tools/resolve_deps.py`) must pick highest versions
  (drawerlayout 1.0.0 has no res → missing `drawerLayoutStyle`).
- d8 rejects a bare directory of .class files — jar program classes first.
- **R8 8.2.2-dev NPE** (`String.length()` on null) on appcompat: caused by
  `MethodParameters` attributes with unnamed parameters (name_index = 0) in
  synthetic constructors, e.g. `ActionBarDrawerToggle$1`. Fix:
  `tools/strip_methodparams.py` removes the attribute from all class files
  before dexing (integrated into `build_manual.py`, idempotent; only appcompat
  + appcompat-resources were affected). Harmless: dex doesn't keep param names.

## Fonts

Fraunces (display/headings), Libre Franklin (body/buttons/lists),
JetBrains Mono (labels/emails/status) — variable TTFs bundled in `res/font`
(offline-first, no Downloadable Fonts). Palette: paper #FCFBF7, ink #1B1B18,
accent #1F4D2E.

## Limits

- Debug-signed APK (not Play Store). Sideload on the G86: enable "install from
  unknown sources" once.
- NOT tested on a real device/emulator — none exists in this VM. First install
  should be verified on the phone: add 2 accounts, log in to each, switch back
  and forth, confirm sessions stay separate.
- Max 5 accounts (5 declared processes). A 6th account needs a new process
  declaration + app update.
- WebView uses the phone's system WebView; Google sign-in may need the Chrome
  UA (already set — no `wv` token) and popup handling (implemented).

## v2 Grafit (2026-12-12)
- UI v2 from an approved UI preview,
  Grafit palette exact values (light: bg #F5F5F4, surface #FFFFFF, ink
  #1C1917, btn #1C1917; dark: bg #0C0A09, surface #1C1917, ink #FAFAF9,
  btn #FAFAF9) in values/ + values-night/colors.xml, DayNight theme.
- Light/Dark toggle in the header, persisted in SharedPreferences
  (theme_mode; default follows system, tap stores explicit choice).
- Home: three-dot mark, "Continue" card (most recently opened account),
  avatar-initial cards with last-opened status, 10-dot slot indicator +
  x/10 count, friendly empty state, pinned bottom add bar.
- Add/edit/delete via bottom sheets with live preview; delete has a
  snackbar "Undo" (session data removed only after the 6s window).
- WebView screen: account chip, progress bar in account color, bottom
  quick-switch dock (avatar per account, ring on current).
- Account limit raised 5 -> 10 (2026-12-12): processes
  :acc1..:acc10 declared, subclasses WebViewAcc1..10Activity.
- Last-opened: registry field + per-slot stamp files
  (files/last_opened_acc<slot>.txt) so WebView processes can record opens
  without writing the shared registry.
- Legacy bright account colors are display-mapped onto Grafit shades by
  slot; the color picker now offers the 7 Grafit account shades.
- Build: APK_OUT=<output>.apk
  python3 tools/build_manual.py (versionCode 2, versionName 2.0;
  VERSION_CODE/VERSION_NAME/APK_OUT env overrides supported).
  Output 6,249,268 bytes, SHA-256
  95e4376d87bbcd93225044168fad619329d23704fff845142f81fdb51c6bb5bb,
  apksigner verify OK (v3), aapt badging package com.musemultiaccount.app.
  Old v1 APK untouched. Still NOT tested on a real device.

## v2.1 crash fix + new icon (2026-12-12)
- v2.0 crashed on the G86 ("keeps stopping"). Root cause NOT proven (no
  device/emulator; Robolectric attempt lost to a VM restart). Real defects
  found and fixed:
  1. AndroidX Startup InitializationProvider missing — manual build does
     not merge library manifests, so EmojiCompat / ProcessLifecycle /
     ProfileInstaller never initialized. Provider + 3 meta-data now
     declared explicitly in the app manifest.
  2. Font-family XML only had app: attrs; added android: attrs so the
     platform font parser (Resources.getFont) works too.
  3. Removed redundant ThemeStore.apply() before super.onCreate in both
     activities (App.onCreate already applies); apply() now guarded.
  4. Clean rebuild: build/manual wiped except debug.keystore (v2.0 was
     built over v1 caches; 2 stale v1 classes were in its dex).
- New Grafit three-dot launcher icon (matches UI v2 header): adaptive
  foreground vector + #1C1917 background, PNG fallbacks mdpi..xxxhdpi.
- JDK: system java vanished after VM restart; Temurin 17 at
  ~/workspace/jdk/jdk-17.0.21.1+2 (prepend its bin to PATH to build).
- APK: app-debug.apk, versionCode 3,
  versionName 2.1, 6,274,686 bytes, SHA-256
  c1ee9dc11455aa042d251604583e7f7d0441d91b36e5941913fd8b67ea16b608.
  apksigner verify OK (v3); manifest shows provider + :acc1..:acc10;
  dex class-reference check: no missing runtime classes.
  Still NOT tested on a real device — verify on the G86.

## v2.2 dock removal (2026-12-12)
- User feedback: quick-switch dock removed from WebView screen (layout block +
  buildDock() + dock-only imports). WebView container (weight=1) now fills
  the freed space; switching stays via account chip / overflow menu / home.
- Clean rebuild (build/manual wiped except debug.keystore).
- APK: app-debug.apk, versionCode 4,
  versionName 2.2, 6,274,686 bytes, SHA-256
  ed74431b433fb346abaac5664dae735b9794830d0a560fa2b347ce1e29534565.
  apksigner verify OK (v3); manifest: :acc1..:acc10 + Startup provider +
  icon; dock code absent from dex. Still NOT tested on a real device.

## v2.3 static fonts (2026-12-12)
- User feedback: APK font did not match the Space mockup. Cause: variable TTFs
  with fontVariationSettings in font-family XML; variable defaults are
  extreme (Fraunces wght 900 + opsz 9, Libre Franklin wght 100) and opsz
  was never set, while the mockup uses Google Fonts auto-opsz.
- Fix: static instances via fontTools varLib.instancer, embedded in
  res/font: Fraunces SemiBold 600 + Bold 700 (opsz 72, SOFT 0, WONK 1),
  Libre Franklin 400/500/600/700, JetBrains Mono 400/500/600. Family XMLs
  point at static files, no fontVariationSettings. Variable sources kept
  in fonts-src/ (outside res). Name tables + OS/2 weight classes fixed.
- Layout weights aligned to mockup roles (textFontWeight): headings
  Fraunces 600, avatar initials Fraunces 700 (were Libre), buttons Libre
  700, mono labels 600, status 700. Snackbar text/action set to Libre
  Franklin (action 700) in code.
- Clean rebuild (build/manual wiped except debug.keystore).
- APK: app-debug.apk, versionCode 5,
  versionName 2.3, 6,312,022 bytes, SHA-256
  df9290cf8f92d19bf9b79225a2c34822d9dd6eb8739bedd112d72dd18c4374b4.
  apksigner verify OK (v3); aapt badging com.musemultiaccount.app 2.3;
  fonts extracted from APK: 9 static TTFs, correct usWeightClass, no
  fvar; manifest: :acc1..:acc10 + Startup provider + icon.
  Still NOT tested on a real device — verify on the G86.

## v2.4 avatar/email/footer font alignment (2026-12-12)
- User feedback after v2.3: avatar initial, email, footer slot still differed
  from mockup. Audit vs mockup CSS: families were right in XML, but
  (1) Fraunces Bold was instanced at display opsz 72 while mockup uses
  Google Fonts auto-opsz (initials render 15-26px) -> re-instanced Bold
  at opsz 24; avatar box was oval + 20sp vs mockup rounded-rect md
  52/23, lg 58/26, chip 34/15 -> new avatar_md/avatar_lg drawables and
  sizes aligned (card/preview/action 52/23, continue 58/26, chip 34/15).
  (2) Email was JetBrains Mono 12sp vs mockup 11px (sheet 11.5px) ->
  aligned, explicit textFontWeight 400. (3) Footer slot sizes were
  swapped: count 12sp->11sp, slot note 11sp->12sp, both mono 400.
- Belt-and-braces: app:fontFamily duplicated next to every
  android:fontFamily in layouts (AppCompatTextViewHelper), and avatar /
  email / count / slot-note typefaces set explicitly in Kotlin from the
  single-weight font files (fraunces_bold, jetbrains_mono_regular).
- Clean rebuild (build/manual wiped except debug.keystore).
- APK: app-debug.apk, versionCode 6,
  versionName 2.4, 6,316,262 bytes, SHA-256
  93976a0ebff7a3226ddb81ca71a777083e1ce22ec5cad9ca063e4a1f5482b867.
  apksigner verify OK (v3); aapt badging 2.4; manifest: :acc1..:acc10 +
  Startup provider + icon; avatar_md/lg + 9 static fonts in APK.
  Still NOT tested on a real device — verify on the G86.
