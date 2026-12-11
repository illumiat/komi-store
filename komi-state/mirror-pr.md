The mirror catalog no longer returns the `direct` entry, so the Official section only rendered "Pick fastest". The official channel disappeared because the UI depended on a catalog row for it.

- Adds a fixed Official/direct row at the top of the Official section.
- Selecting it sets `MirrorPreference.Direct` directly, without depending on the catalog.
- "Pick fastest" and dynamic OFFICIAL mirrors remain below it.
- The direct option survives an empty/failed mirror catalog.

Verified with spotlessApply, detekt, :feature:tweaks:presentation:jvmTest and :androidApp:assembleDebug.