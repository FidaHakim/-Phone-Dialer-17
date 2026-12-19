# Security Policy

## Reporting a Vulnerability

Please **do not** open public GitHub issues, discussions, or pull requests for security vulnerabilities.

Instead, report security findings privately through GitHub's **Security Advisories** tab ("Report a vulnerability") or by emailing **efootball909050@gmail.com** with:

- A clear description of the vulnerability and affected component
- Steps to reproduce or a minimal proof of concept
- Affected Android version, device model / OEM ROM (if device-specific), and app version

## Scope

This security policy covers:

- The core **Phone** Android application (`InCallService`, `CallScreeningService`, `CallSessionActivity`, and UI permissions)
- The offline **Local Call** service (`:localcall` Wi-Fi LAN and Bluetooth RFCOMM signaling/media transport)
- Local persistence (`Room` database, call recording storage, and `DataStore` preferences)
- Build and CI/CD pipelines under `.github/workflows/`

## Response Timeline

- **Acknowledgment:** Within **7 days** of receiving a report
- **Assessment & Status Update:** Within **14 days**, including confirmation of scope and remediation planning
