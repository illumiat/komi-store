Fixes the probabilistic skeleton hang in Detail.

- latest release no longer starts before the repository request; it starts after the header paints, so it cannot occupy the shared proxy/connection first.
- The latest wait is bounded to 15s; on timeout the full list path takes over.
- A 20s header watchdog clears the skeleton into an error/retry state if the repo request never returns.
- Latest release endpoint, asset skeleton, theme switch, deferred switch, auth fixes and DB24 included.

versionCode 23 / 1.9.4, DB 24, debug-keystore signed.
SHA-256: a08425b74e30cdb68e2624af9f18868840fbbba384f6ca3df0dfd15b75474451