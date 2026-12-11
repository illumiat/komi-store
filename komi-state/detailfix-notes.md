Signed test build of #1171 including the detail CTA fixes.

- Detail refresh now pushes the refreshed InstalledApp into UI state.
- Opening a repo with an available update selects the update target release.
- The update CTA wins over same-tag installed detection, including non-timestamp tags such as testbuild-...-20261022.

Verified on device: Komi Store prerelease detail shows "Update to testbuild-final2..." immediately, without leaving the page.

SHA-256: d06ae00ac70b0fa78b4499108bbe7eec9626fd5bceeb7e7fe2754e7607dd9de7
DB version 24; downgrading is not supported.