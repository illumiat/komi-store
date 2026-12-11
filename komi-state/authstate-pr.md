The OAuth worker returns the PKCE state as `appState.signature`, for example:

```
githubstore://auth?handoff=...&state=<redacted-state-sample>
```

`DeepLinkParser` only accepted `[A-Za-z0-9_-]+`, so the dot made it reject the callback before the ViewModel could compare the saved state.

- Accept dotted base64url segments for `state` only.
- Keep `handoff` strictly base64url, no dots.
- Keep the 256-char bound and exact saved-state comparison.
- Tests: signed state accepted, unsigned accepted, illegal state rejected, dotted handoff rejected, error callback carries signed state.

This does not fix the separate worker/backend `exchange_failed`; that must be diagnosed from worker logs.