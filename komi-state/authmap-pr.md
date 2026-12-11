Maps the worker's OAuth callback reasons to typed errors instead of always showing `AuthError.Unknown`.

- `exchange_failed_github_rate_limit` -> `RateLimited`
- `exchange_failed_github_bad_verification_code` / `state_missing_or_expired` / `invalid_state` -> `CodeExpired`
- `exchange_failed_github_unreachable` / `exchange_unreachable` -> `Unreachable`
- `access_denied` -> `Denied`
- unknown / generic `exchange_failed` stays `Unknown`

State/session checks are unchanged. Adds mapping tests for every reason.