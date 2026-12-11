The callback collapsed every backend exchange failure into `exchange_failed`, so neither the app nor the error page could distinguish rate limiting, expired state, or a bad code.

- Read a bounded backend error body on non-2xx.
- Echo a safe `/^[a-z0-9_]{1,40}$/` code as `exchange_failed_<code>`; otherwise keep `exchange_failed`.
- Forward `retry_after` (delta seconds, <= 1 day) to the deep link and show it on the page.
- Log status, safe reason, state prefix, retry_after, and a redacted body snippet; verifier/code/state/token are redacted.
- Success path unchanged; original state still returned.