# Changelog

Versions follow [semantic versioning](https://semver.org).

## 0.2.0 (2026-12-17)

The first public APK.

### New
- **Sign up** with an NID scan and a face scan, by touch, keyboard or voice.
- **Face login:** the app opens straight to Home when it recognises you. Otherwise it asks for the phone's lock.
- **Fraud protection:** every payment is checked before you confirm. The app can warn you, ask twice or refuse, and says why. You can also ask about a number or report it.

### Changed
- **The APK no longer contains any keys.** The AI key is on the server, and each install gets its own token.
- The consent screen now says that assistant requests go through our server to Google's AI.

### Good to know
- All money is pretend, and the NID isn't checked against the government database.
- If you have a build shared before 0.2.0, uninstall it first.
- The first request after a quiet spell can take about half a minute, while the free server starts.

## 0.1.0

The MVP: Bangla-first voice banking with an AI agent, send money, recharge, QR payments and connected agents. Shared inside the team only.
