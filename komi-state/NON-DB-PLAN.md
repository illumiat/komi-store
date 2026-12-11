# Non-DB remaining work after reading the contracts

Read: `AGENTS.md`, `DB-NAMING.md`, `DIAGNOSTICS.md`, `docs/agents/sign-in.md`,
`feature/apps/CLAUDE.md`, `feature/details/CLAUDE.md` from
`stack/update-evidence-main` / latest fork branch.

DB work is owned by another thread. This file covers only the rest.

## Contract constraints

- DB PR owns every schema, migration, entity column, codec, DAO and KSP export.
  Main/UI PRs consume the shape and must not add schema or migration files.
- One update path: snapshot -> decision -> `UpdateStore.commit`; no second
  verdict/write path in Details or Library.
- Diagnostics go through the shared `DiagnosticReporter`; no direct persistent
  writers or unstructured logs in update/DB/UI layers.
- Existing DB25 exception text says `updateStateRevision` is removed in DB26 and
  replaced by `update_fences.revision`; any remaining code must use the new shape.
- Do not reopen `#1242`; extract only the missing non-DB pieces.

## Covered by current open PRs

- update evidence / fence / DB25 parity: `#1287` -> `#1288`
- update UI / recovery / unknown / forced-selection UI: `#1295`
- auth error mapping: `#1215`
- detail deferred sections: `#1218`
- settings/card wrapping: `#1223`
- detail theme switch `#1217`: closed, out of scope

`#1288` says DB25 verdict parity covers same-tag, same-release, filename
rebuild, forced selection, unreadable file and timestamp tags. So the old
asset-rebuild **decision** logic should not be reimplemented. The per-app
toggle/UI still needs confirmation against `#1287`/`#1295`.

## Truly remaining non-DB work

### 1. Detail first-paint / performance
Not covered by `#1287/#1288/#1295`.

Source: old draft `#1242` (closed), commits `d9e66f75..d577ec7b`.

Needs:

- rebase onto current main + `#1218`;
- keep the current `DetailsScreen`/`DetailsViewModel` structure, do not restore
  the old integration state machine;
- no DB, no migrations, no update writes;
- report decisions through existing diagnostics only if touching the update path.

### 2. Detail refresh -> Library sync
`#1288` says forced selection stays on the stored binding; `#1295` wires
forced-selection UI. Verify these already cover the draft's
`recordRefreshedRelease` behavior before adding anything.

If a gap remains:

- use the single `UpdateStore` path;
- do not reintroduce `recordRefreshedRelease` as a second writer;
- no DB changes in this PR.

### 3. Auth polling policy
`#1216` is open and is the right base; `#1215` must merge first.

Needs a small policy object, not more conditionals in
`AuthenticationViewModel`:

- server interval floor;
- desktop vs mobile default;
- resume gate by last poll;
- 429 cooldown;
- tests.

No DB, no update-stack changes. Keep the backend limits from `sign-in.md`
(200 polls/hour per IP) authoritative.

### 4. Detail deferred `#1218`
Open, non-DB. Rebase onto current main; preserve the single loading frame and
the current update path. No schema.

### 5. UI wrapping `#1223`
Open, non-DB, but its diff is almost whole-file rewrites of `KomiList` and
`LibraryRow`. Reapply only:

- SettingsRow title/subtitle wrap;
- Library version line wrap;
- current review stars and group layout must survive.

Do not cherry-pick the old whole-file diff.

## Do not do

- Do not add DB columns, migrations, exported schemas or codecs outside the DB PR.
- Do not reopen `#1242`.
- Do not add a second update verdict/writer for Details.
- Do not add diagnostic file writers; use the shared reporter.
- Do not discuss/close backend PRs as part of this app work.

## Suggested order

1. Confirm `#1288/#1295` coverage of forced selection and toggle.
2. Rebase `#1218` and `#1223` on latest main.
3. Rebuild detail performance as a new PR on top of `#1218`.
4. Rewrite `#1216` as a policy object on top of `#1215`.
5. Only if a real gap remains, add the detail sync as a small PR on top of
   `#1288` and `#1295`, using the single update store.
