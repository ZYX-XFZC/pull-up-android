# Third-party notices

## Google Material Symbols Rounded

This project includes a curated set of Google Material Symbols Rounded icons as
Android VectorDrawable XML files under `app/src/main/res/drawable/`. The files
were downloaded from Google's official Material Symbols asset host. They are
licensed under Apache License 2.0; the full license text and per-icon asset
records are in [`third_party/material_symbols/`](third_party/material_symbols/).

- Copyright: Google
- Icon browser and XML downloads: https://fonts.google.com/icons
- Source repository: https://github.com/google/material-design-icons
- License: https://www.apache.org/licenses/LICENSE-2.0.txt

The application does not depend on `androidx.compose.material:material-icons-extended`.
`IconSet.kt` maps app semantics to the checked-in vector resources and applies
explicit Compose tint at render time.
The adaptive launcher icon also uses Google's `music_note` symbol, scaled to
the launcher safe area on a Material 3 primary-color background. Its asset is
listed with the other symbols in [`third_party/material_symbols/NOTICE.md`](third_party/material_symbols/NOTICE.md).

## Dream Han Sans CN W19

The UI bundles the unmodified Dream Han Sans CN W19 font at
`app/src/main/res/font/dream_han_sans_cn_w19.ttf`.

- Project: https://github.com/Pal3love/dream-han-cjk
- License: SIL Open Font License 1.1
- License text: [`third_party/fonts/dream-han-sans/OFL-1.1.txt`](third_party/fonts/dream-han-sans/OFL-1.1.txt)
- Copyright and reserved-name notices are included in the license file.
