As requested in #1155, this is just the tablet width cap for the Classic tab card, without the top-header option.

- The tab card is capped at 560dp on wide screens and centred; phones keep their full width.
- The FAB follows the card's end instead of the screen edge.
- No other layout or behaviour changes.

`spotlessApply`, `detekt`, `:androidApp:lintDebug` and `:androidApp:assembleDebug` pass locally.