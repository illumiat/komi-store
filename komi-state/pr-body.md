Stacked on #1148 / #1152 (the Classic tab card). Default behavior stays exactly as #1152; this adds an independent option to move the tab card's search field and actions above the content.

## What changes

- **Independent toggle**: Settings → Tweaks → Appearance → "Search and actions on top". Off by default.
- **Top header**: the search field and the screen's actions render above the content, blended into the page instead of a second card. They collapse with the scroll offset continuously (height + offset both driven by the same value); the nested-scroll connection never consumes scroll.
- **Bottom card**: with the option on it is navigation-only, fully collapses while scrolling, keeps a floating gap above the bottom edge, and its width follows the number of tabs (phones full width, tablets compact and centred). With the option off the card is untouched.
- **Profile**: no search field or top header; the screen keeps its normal layout.
- Thresholds and `mutableStateOf`-driven fold flip removed; the header uses `mutableFloatStateOf` collapse.

## Verification

- `spotlessCheck`, `detekt`, `:composeApp:lintDebug`, `:composeApp:assembleDebug` pass locally.
- Installed and smoke-tested on a tablet build; toggle persists and the header/nav layouts render.

The toggle is deliberately scoped to the tab card; nothing else in the app changes when it is off.