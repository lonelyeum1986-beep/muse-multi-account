# Binary assets

These folders hold the binary files that are not committed through the
text-only push path. Upload the actual files here through the GitHub
web interface (Add file → Upload files), then copy them to their real
locations before building:

- `fonts/` → `app/src/main/res/font/`
  - fraunces_bold.ttf, fraunces_semibold.ttf
  - jetbrains_mono_medium.ttf, jetbrains_mono_regular.ttf,
    jetbrains_mono_semibold.ttf
  - libre_franklin_bold.ttf, libre_franklin_medium.ttf,
    libre_franklin_regular.ttf, libre_franklin_semibold.ttf
- `launcher-icons/` → `app/src/main/res/mipmap-<density>/`
  - ic_launcher.png and ic_launcher_round.png for mdpi, hdpi, xhdpi,
    xxhdpi, xxxhdpi
- `libs/` → `libs/` at the project root
  - AndroidX/Material .aar and .jar dependencies; the exact list is in
    `libs/resolved.txt` and they can be re-downloaded with
    `tools/resolve_deps.py` instead of uploading them.
