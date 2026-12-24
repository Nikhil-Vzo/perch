# Security Policy

## Reporting a Vulnerability
Please **do not** open a public issue containing exploit details, personal data, or credentials.

Instead, open a private security advisory via GitHub's **Security → Report a vulnerability** tab on this repository.

## Security & Privacy Highlights
- Zero `INTERNET` permission in `AndroidManifest.xml`.
- Zero third-party analytics, ads, or native C++ libraries.
- `PerchA11y` skips password fields and banking/payment packages and never logs or persists typed text.
- Signing keys are never checked into git.
