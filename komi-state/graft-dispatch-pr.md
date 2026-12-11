Subagents do not inherit this conversation, so the repo-graph guidance must travel in the dispatch prompt.

Adds an AGENTS.md section:
- graft is local to this repository only.
- Before reading large files: `graft ask` / `graft skeleton`.
- After changing a public function: `graft callers <symbol> -d 2`, report affected call sites.
- No `graft init`, no `graft build --deep`, and no trusting Kotlin call edges without compiler/tests.

Includes a copyable prompt block for future subagent dispatches.