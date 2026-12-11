Adds a cached latest-release endpoint for the Detail first paint.

- GET /v1/releases/{owner}/{repo}/latest (shape follows the existing releases route) returns the newest non-prerelease, non-draft release with assets.
- Uses the existing GitHub client/token pool and resource cache; 5-minute freshness, stale fallback on rate limit.
- 404 when the repo has no stable release; negative caching for 5 minutes.
- Forge-host requests return unsupported_host.
- Tests: success, cache hit + TTL, rate-limit stale, 404, forge rejection.