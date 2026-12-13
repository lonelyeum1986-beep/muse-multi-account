# Muse Multi-Account

An Android app for using multiple Muse accounts side by side. Each
account runs in its own WebView process with separate storage, so every
account stays signed in independently. Up to 10 accounts, with a
light/dark theme toggle.

![Screenshot](docs/screenshot.png)

## How it works

1. Add an account with a name and email label.
2. Tap the account to open Muse and sign in inside the app.
3. Switch accounts with one tap. Sessions never mix, because each
   account slot is a separate Android process with its own WebView data.

## Building

This repository contains the source code and the manual build scripts
in `tools/`. Binary assets (fonts, launcher icons, dependency
libraries, build output) are not included. See `BUILD-NOTES.md` for the
build procedure and version history.

## Privacy and license

See [PRIVACY.md](PRIVACY.md) and [LICENSE](LICENSE) (MIT).

## Disclaimer

Unofficial community project. Not affiliated with or endorsed by Meta.
Muse is a product of Meta; this app simply opens muse.ai in
isolated WebView sessions.
