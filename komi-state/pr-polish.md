Small reviewable UI fixes.

- Settings rows wrap the title (2 lines) and subtitle (4 lines) instead of ellipsizing.
- Library cards allow 4 lines for the version/update line, so a version pair plus date is not truncated in the staggered grid.
- Ordinary list rows keep their single-line behaviour; only SettingsRow opts into wrapping.

No schema or behaviour change.