Library re-reads rows when returning from Details.

- AppsRoot re-reads installed_apps on every composition return, not only ON_RESUME.
- Detail refresh now writes then returning back immediately reflects the row.
- Includes unified writer, same-tag guard, distinct unknown-tag publish-time detection.

versionCode 23 / 1.9.4, DB 24, debug-keystore signed.
SHA-256: 21a380b7f1687fa1b70621546c0b03422f17533a35b6e031b6650c87fd148f0b