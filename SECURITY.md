# Security Policy

## Reporting a vulnerability

Please do not publish exploitable vulnerabilities, private WhatsApp session data or pairing credentials in a public issue. Contact the repository maintainer privately through the contact channel listed on the GitHub profile or repository metadata.

Include:
- A concise description and impact.
- Affected version and Android version.
- Reproduction steps that do not expose private data.
- Relevant logs after removing phone numbers, JIDs, tokens and message content.

## Sensitive data

Never commit or share:
- WhatsApp auth/session directories (including `wa_auth/`).
- Pairing codes, QR data, phone numbers or JIDs.
- `local.properties`, keystores, signing passwords or API credentials.
- Private media files or unredacted logs.

The app stores WhatsApp pairing state in its private local storage. Treat a device backup containing app data as sensitive.
