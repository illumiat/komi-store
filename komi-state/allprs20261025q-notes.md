Same-tag refresh fix.

- A detail refresh no longer turns a same-tag row with no installed asset identity into a permanent update.
- Tag adoption refuses to relabel installedVersion when installed digest contradicts latest digest.
- Tests: same-tag refresh guard, digest-mismatch tag guard, core:data suite.
- Includes detail first-paint/parallel sections/skeleton and prior fixes.

versionCode 23 / 1.9.4, DB 24, debug-keystore signed.
SHA-256: 0492bf4e39848182bfad6af7023d63fe4c85a7b16ea81171decf796d0c15ec91