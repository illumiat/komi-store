Device-code polling was running every 6 seconds from the moment the code was shown. Backend limits device polls to 200/hour/IP, so 6s (600/hour) exhausts it long before the user finishes authorizing, producing the "too frequent" failure when they confirm on GitHub.

- Minimum interval is now 30 seconds (120/hour), still inside GitHub's 15-minute code window.
- `slow_down` backoff can grow to 120 seconds.
- A rate-limit result now sets a 60-second retry cooldown and stops the polling loop, so repeated taps cannot immediately re-hit the backend.
- Polling still starts when the code is shown because "user opened GitHub" cannot be defined reliably; the interval/cooldown is the hard limit.

Verified with spotlessApply, detekt, :feature:auth:presentation:jvmTest and :androidApp:assembleDebug.