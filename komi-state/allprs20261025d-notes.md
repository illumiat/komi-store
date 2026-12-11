Latest test build with the auth error handling and the Detail theme toggle.

- #1215 typed OAuth callback errors
- #1216 device-code polling paced at 30s with a 60s rate-limit cooldown
- #1217 "Detail pages follow app theme" switch
- #1211/#1212/#1213 install identity and revision CAS
- #1192 library resume re-read

This build does NOT include the Detail loading/parsing optimization; that is the next PR.

versionCode 23 / 1.9.4, DB 24, targetSdk 37, debug-keystore signed.
SHA-256: 298cd4e3da6d3176087e8453f4683fd3ffdf420ff2d1f1f9213eee8014d754ec