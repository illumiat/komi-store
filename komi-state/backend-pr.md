Makes `/v1/oauth/exchange` failures actionable instead of a generic 400/502.

- GitHub 429, 403 with `x-ratelimit-remaining: 0`, or `Retry-After` now returns HTTP 429 `{"error":"github_rate_limit"}` with `Retry-After` (default 600s).
- Existing upstream errors stay mapped: `github_bad_verification_code`, `github_incorrect_client_credentials`, `github_redirect_uri_mismatch`.
- Unknown upstream errors map to `github_unknown` / `github_unreachable` without leaking response bodies or secrets.
- Adds service and route tests for 429, primary-limit 403, bad code, unknown 400/500, and no secret/token leakage.