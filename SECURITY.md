# Security Policy

## Supported Versions

| Version | Supported |
| ------- | --------- |
| 1.0.x   | Yes       |

## Reporting a Vulnerability

Please **do not** open a public GitHub Issue for security vulnerabilities, signing key leaks, or privacy regressions.

Instead, contact the maintainer **Tamal Mitra** privately via GitHub Security Advisories (**Security → Advisories → Report a vulnerability** in this repository) and include:

1. Affected version (`VERSION_NAME` and `VERSION_CODE` from `version.properties`)
2. Reproduction steps or proof of concept
3. Potential impact and suggested remediation (if known)

## Keystore & Secret Hygiene

- Never commit `.jks`, `.keystore`, `.env`, or API keys to the repository.
- Release APKs are signed exclusively using the persistent keystore stored in GitHub Actions Secrets (`UPLOAD_KEYSTORE_BASE64`).
- Always verify downloaded APKs against the `SHA256SUMS.txt` file attached to each release.
