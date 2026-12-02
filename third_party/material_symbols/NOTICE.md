# Material Symbols Rounded notice

This application includes selected Google Material Symbols Rounded Android
VectorDrawable XML files downloaded from Google's official Material Symbols
asset host. They are licensed under Apache License, Version 2.0. The complete
license is included as [`LICENSE-2.0.txt`](LICENSE-2.0.txt).

- Copyright: Google
- Official icon browser and Android XML export: <https://fonts.google.com/icons>
- Official source repository: <https://github.com/google/material-design-icons>
- Official Material Symbols licensing guide: <https://developers.google.com/fonts/docs/material_symbols>
- License: <https://www.apache.org/licenses/LICENSE-2.0.txt>
- Asset endpoint pattern: `https://fonts.gstatic.com/s/i/short-term/release/materialsymbolsrounded/{icon}/{variant}/24px.xml`
- Asset variation: Rounded, 24dp, default fill unless listed below as `fill1`

| Drawable | Google symbol | Variant |
| --- | --- | --- |
| `ic_launcher_foreground.xml` | `music_note` | `default` (scaled into adaptive-icon safe area) |
| `symbol_add.xml` | `add` | `default` |
| `symbol_album.xml` | `album` | `default` |
| `symbol_chevron_down.xml` | `expand_more` | `default` |
| `symbol_heart.xml` | `favorite` | `default` |
| `symbol_heart_filled.xml` | `favorite` | `fill1` |
| `symbol_home.xml` | `home` | `default` |
| `symbol_library.xml` | `library_music` | `default` |
| `symbol_more.xml` | `more_vert` | `default` |
| `symbol_next.xml` | `skip_next` | `default` |
| `symbol_pause.xml` | `pause` | `default` |
| `symbol_play.xml` | `play_arrow` | `default` |
| `symbol_prev.xml` | `skip_previous` | `default` |
| `symbol_repeat.xml` | `repeat` | `fill1` |
| `symbol_repeat_off.xml` | `repeat` | `default` |
| `symbol_repeat_one.xml` | `repeat_one` | `default` |
| `symbol_search.xml` | `search` | `default` |
| `symbol_settings.xml` | `settings` | `default` |
| `symbol_shuffle.xml` | `shuffle` | `fill1` |
| `symbol_shuffle_off.xml` | `shuffle` | `default` |
| `symbol_timer.xml` | `timer` | `default` |

The vector paths are the downloaded Google assets. The XML tint reference uses
`?android:attr/colorControlNormal` for Android resource compilation; `IconSet.kt`
applies the selected Material 3 color through Compose `ColorFilter.tint`.
