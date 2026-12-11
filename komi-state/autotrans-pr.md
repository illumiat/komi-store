Fixes the "auto translate repository" setting showing no effect.

Root cause: auto-translation ran and wrote `aboutTranslation` / `whatsNewTranslation`, but after the post-#666 Details rewrite those states belong to the separate About / What's New screens. `DetailsScreen` rendered raw `readmeMarkdown` and release description, so the translation was invisible.

- `RawDetailsStateMapper` now shows the translated README, its language label, and translated release notes while a translation is active; raw fields stay untouched.
- Auto-translate is re-evaluated on initial load, release selection and refresh.
- Skips blank target, same source/target language, already translated text and providers without credentials.
- Automatic failures degrade silently; manual translation is unchanged.
- Turning the setting off clears automatic translations; turning it on fills them.

The Library staggered grid needs no change on the latest mainline: it already contains #1173 (`LazyVerticalStaggeredGrid` + full-line spans). The earlier report came from a build based on an older mainline.