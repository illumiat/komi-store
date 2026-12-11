Adds a "Detail pages follow app theme" switch (default ON).

Today Details/Markdown/About/What's New call `isSystemInDarkTheme()` directly while the rest of the app uses `mainState.isDarkTheme ?: system`. When the two differ, the Details page regenerates its MaterialKolor palette and appears to switch to a different color scheme.

- ON: every Details page reads the app's resolved dark state (`LocalAppDarkTheme`).
- OFF: restores the previous system-dark behavior.
- Setting persists via TweaksRepository (`detail_follow_app_theme`) and updates without restart.
- Tests cover ON/OFF in both polarities.
- All user-visible strings added for every locale.

No loading, caching, sync, navigation or auth behavior is changed.