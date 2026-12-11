## Why

Some repositories rebuild an asset inside the same release instead of cutting a new tag. FongMi/Release is the reported case: the module tag and publishedAt stay unchanged, while each runtime asset is replaced.

Device state before this fix (all rows share releaseId 406516802 and publishedAt 2026-10-08T07:07:40Z):

| package | installed | resolved | old verdict |
|---|---|---|---|
| com.fongmi.runtime.nodejs | runtime-nodejs-1.0.5 | runtime-nodejs-1.0.6 | **0** |
| com.fongmi.runtime.python | runtime-python-1.1.0 | runtime-python-1.1.2 | **0** |
| com.fongmi.runtime.quickjs | runtime-quickjs-1.0.7 | runtime-quickjs-1.0.9 | **0** |
| com.fongmi.runtime.mpv | runtime-mpv-1.0.10 | runtime-mpv-1.1.0 | **0** |

The old same-tag rebuild rule required a later publish time. A forge that replaces the asset in place violates that assumption, so the plugins were permanently held at "up to date".

## Change

One change in UpdateVerdict:

`	ext
same tag
+ same releaseId
+ matched assetId > installed assetId
+ installed bytes differ
=> rebuild, even when publishedAt is equal
`

Existing behavior is preserved when:

- the tag changed;
- the asset bytes are equal;
- the asset identity did not advance;
- publish time did advance (still handled by the old path).

This is intentionally the minimal mainline fix. It does not add a database column, a UI toggle or a filename parser.

## Tests

`	ext
core:domain jvmTest
core:data jvmTest
spotlessApply
detekt
`

## Note

The per-app switch and filename-assisted ordering are a separate stacked change; they depend on the DB 24 revision stack and are not part of this PR.