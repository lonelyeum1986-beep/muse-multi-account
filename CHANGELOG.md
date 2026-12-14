# Changelog

## 2.5 — 2026-12-14
- Fix attachment (+) button doing nothing: implement the WebView
  file chooser so photos/files can be picked and sent (multi-select
  supported).
- In-app update check: the app checks GitHub Releases (daily, or tap
  the footer) and can download and install a newer version directly.

## 2.4 — 2026-12-12
- Avatar initial, email, and footer slot typography aligned with the
  design mockup.

## 2.3 — 2026-12-12
- Static instanced fonts embedded so text rendering matches the
  mockup exactly (variable fonts rendered differently on device).

## 2.2 — 2026-12-12
- Quick-switch dock removed from the WebView screen; account switching
  moved to the header chip, giving the web content full height.

## 2.1 — 2026-12-12
- Crash fixes on startup.
- New three-dot app icon.

## 2.0 — 2026-12-12
- Grafit palette redesign with light/dark toggle.
- Account limit raised from 5 to 10, each in its own process.
- Add/edit/delete account sheet with live preview and undo.

## 1.0
- First release: multiple isolated Muse accounts in one app, each
  with separate WebView storage and sign-in session.
