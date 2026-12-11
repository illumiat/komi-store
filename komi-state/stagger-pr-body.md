The Library grid was a `LazyVerticalGrid`: every row took the height of its tallest card, so the columns always lined up no matter how much content a card had.

- Switched to `LazyVerticalStaggeredGrid` with the existing width-capped staggered cells.
- Section headers, the updates banner and the trailing spacer use `StaggeredGridItemSpan.FullLine`.
- Kept the width caps, scrollbar, arrow-key scrolling, pull-to-refresh and content padding.
- Removed `KeepAtTopWhenSectionsChange`, which depended on fixed row positions.

Verified on the tablet: the two columns now flow independently (e.g. a short card is followed by the next card at a different height on the other side). `spotlessApply`, `detekt`, `:feature:apps:presentation:jvmTest` and `:androidApp:assembleDebug` pass.