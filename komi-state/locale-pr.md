An audit against the base `values/strings.xml` found the same nine keys missing from all 13 locales:

- `show_tabs`
- `repo_layout_title` / `repo_layout_list` / `repo_layout_grid`
- `apps_tag_updates_ignored` / `apps_tag_skipped` / `apps_tag_asset_filter`
- `apps_variant_stale_pick`
- `apps_no_release_found`

Added translated values for: Arabic, Bengali, Spanish, French, Hindi, Italian, Japanese, Korean, Polish, Russian, Turkish, Simplified Chinese, Traditional Chinese.

The installer strings from the external-installer work were already translated in every locale, so they are unchanged.

Verification: every locale now reports `missing=0` against the base key set; `:androidApp:assembleDebug` passes.