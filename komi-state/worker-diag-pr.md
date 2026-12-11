The worker currently collapses every backend `/v1/oauth/exchange` failure into `exchange_failed`, so neither the app nor the browser can tell whether the cause was `state_missing_or_expired`, `pkce_mismatch`, `github_bad_verification_code`, `github_unreachable`, or a rate limit.

- Log the backend status and first 200 chars of the failure body, with the state prefix for correlation.
- If the body is JSON with a safe `error` code, return `exchange_failed_<code>` to the app; otherwise keep `exchange_failed`.

No token, verifier, or secret is logged. This is a diagnostic-only change needed to finish the login failure investigation.