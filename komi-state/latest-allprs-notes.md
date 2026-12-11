Latest upstream main plus all our submitted PRs, built as one package.

- Base: upstream main 19eb74474 (reviews expressive + review fixes).
- Open PRs included: #1211, #1212, #1213, #1215, #1216, #1217, #1218, #1223, #1241.
- Also includes the integration work not yet PR'd: detail first-paint/parallel sections, library sync, unified update writer.
- DB 24 (revision CAS stack). Does not include the unsubmitted DB 25 per-app toggle.
- Version code 23 / 1.9.4. Debug-keystore signed.

Merge conflicts resolved:
- strings: union of main review keys and our new keys/plurals;
- AppsViewModel: kept reviewsRepository ratings block and library DB re-read block;
- DetailsRoot: kept reviews and skeleton imports;
- DetailsViewModel: kept reviews preview, removed the duplicate auto-translate call left by the merge.

APK SHA-256: 68b980d5b0bc46ab03c433186f91271e9898fdbfb8f6b534797879cf88fe4c94