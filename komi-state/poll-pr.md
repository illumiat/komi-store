Stacked on #1215.

Device-code polling was running every 6 seconds from the moment the code was shown. Backend limits device polls to 200/hour/IP, so 6s (600/hour) exhausts it before the user finishes authorizing.

- Minimum interval is now 25 seconds (144/hour), still inside GitHub's 15-minute code window.
- Polling starts only after the user taps "Open GitHub" or "Copy code", or when the screen resumes; not immediately when the code appears.
- `slow_down` backoff can grow to 60s.