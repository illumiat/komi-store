Added the last fallback: an abandoned parked install no longer stays pending forever.

If neither the package broadcast nor `PackageManager.lastUpdateTime` proves the install (user cancelled, the session was dropped, or the event never came), sync now:

- clears the pending pointer and the pending identity after 24h (`pendingInstallStartedAt` timeout),
- deletes the parked file,
- keeps the installed identity untouched (the old build is still what is installed).

Order of the resolution: proven by `lastUpdateTime` → settle; otherwise expired → drop; otherwise keep waiting.

Test: `an_abandoned_park_is_dropped_after_the_timeout`. Full gates are green, and `testbuild-all-prs-20261021c` carries the change.