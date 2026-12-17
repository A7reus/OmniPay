# OmniPay MVP

**কথা বলেই ব্যাংকিং, AI এজেন্টের সাথে.** An AI-powered, voice-first, agentic mobile banking app for Bangladesh, by team **JU_MergeConflict**.

Android · Kotlin · Jetpack Compose · Gemini function calling · native Android speech · FastAPI server. Accounts and identity checks are real and on the server. Money, balances and transactions are samples on the phone.

## Install

Download the APK from [**Releases**](https://github.com/A7reus/OmniPay/releases/latest) on an Android 8.0+ phone and open it. Android asks you to allow installs from your browser. Nothing needs to be set up: the app talks to the team's server, so it needs internet to sign up, log in and open.

**Updating:** install the new APK over the old one. Accounts made in 0.2.0 have to sign up again. What changed in each version is in [`CHANGELOG.md`](CHANGELOG.md).

If you have an older build shared before version 0.2.0, uninstall it first. It was signed differently, so Android refuses to update it.

## Setup for development

1. Install the current stable **Android Studio** (it must support Android Gradle Plugin 9.5) and JDK 17 or newer. Gradle downloads the rest, including SDK platform 37.2.
2. `git clone https://github.com/A7reus/OmniPay.git` and open it. Android Studio creates `local.properties` with your SDK path. **No API key is needed.**
3. Build and test:
   ```bash
   ./gradlew assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
   ./gradlew test
   ```

The app uses the team's server unless `local.properties` says otherwise: `BACKEND_URL=http://localhost:8000` for your own (see "Run the server yourself"), or `BACKEND_URL=` for none.

Opening an account needs the server. In the debug build's demo account, the app also runs offline: balance, recent transactions and navigation work through a small keyword fallback.

## No secrets in the app

Anyone can unpack an APK, so nothing secret may go into it.

- The **Gemini key** is only on the server. The app sends the conversation to the server, which calls Gemini.
- Each install asks the server for **its own random token** the first time it runs, and keeps it encrypted. The server stores only a hash of it.
- The token tells installs apart and limits them (400 AI requests a day each, 4,000 for everyone). It doesn't prove that the caller is really the app. Who the user is gets proven by face, fingerprint or PIN, which ties the token to their account.

## Run on a real phone (recommended)

Use a real phone for speech, fingerprint or face, and the camera. Enable USB debugging, then run `./gradlew installDebug`.

Before you start:
- **Fingerprint (optional):** add a finger in the phone's settings to try it. The phone's own screen lock isn't used.
- **Bangla speech-to-text:** install or update the Google app and *Speech Recognition & Synthesis*. For offline use, open the phone's settings → *Google voice typing* → *Offline speech recognition* → add **বাংলা (বাংলাদেশ)**. Menu names vary by phone.
- **Bangla text-to-speech:** settings → *Text-to-speech output* → Google engine → install voice data → Bangla.

On an **emulator**, use the keyboard button in the assistant, open the demo account (debug builds only; it skips the identity check), and use *গ্যালারি থেকে নিন* on the QR screen.

## Sign up and log in

Works by touch, keyboard or voice, in Bangla or English. Every step is read aloud.

**Sign up:** consent → mobile number → NID scan → check the details → face scan → OmniPay PIN → fingerprint (optional).
**Open the app:** it recognises your face and goes straight to Home. If it can't, use your OmniPay PIN, or your fingerprint if you set it up. The same check approves payments, and logs you in on any phone with your mobile number.

- The NID scan takes the picture by itself, says what to fix, and turns on the flash in the dark. Anyone who can't scan can type or say the details.
- The face scan gives directions such as "move the phone up a little", and any gesture can be swapped.
- The PIN is only typed on OmniPay's own keypad. The assistant never asks for it, and it is never taken from speech.
- Of the NID, only the last 4 digits are kept. The server keeps the face as encrypted numbers and the PIN as a protected hash. No pictures are sent.
- The account is on the server, so it opens on any phone. The balance and transactions are sample data on each phone.
- A spoken NID number goes through the phone's speech service, which may be online. Typing or scanning keeps it on the phone.

Debug builds also have **open the demo account, no NID** on the first screen: the sample user 01710000000, for demos and emulators.

How signing in works, how accurate the face check is, and its weak points: [`docs/identity.md`](docs/identity.md).

## Using it without looking at the screen

Nobody has to find a button, or read a message, before the voice works.

- **Hold volume-up** anywhere in the app, also during sign-up, to turn on the mic. A short press still changes the volume.
- **On first launch** OmniPay greets the user, explains that button, and turns on the mic by itself. Saying "ভয়েস গাইড" or "voice guide" turns on accessibility mode. It turns on by itself for people who use TalkBack.
- **In accessibility mode** the mic also opens after each greeting and each answer. Open the app, be recognised, and talk: no touch at all.
- Hands-free from outside the app: "Hey Google, open OmniPay".

Android itself asks for permission to use the microphone once, and that needs one tap. OmniPay says where to tap.

## Try these voice commands

Open the demo account (above) so the numbers match. Reset first: Settings → **ডেমো ডেটা রিসেট** (balance ৳১২,৪৫০.৭৫). Open `docs/demo-qr.png` on another screen.

| # | Say | Expected |
|---|---|---|
| 1 | "OmniPay, আমার ব্যালান্স কত?" | Speaks ৳১২,৪৫০.৭৫ and shows a balance card |
| 2 | "আমার লাস্ট ট্রানজেকশনগুলো দেখাও" | A list card, with the latest ones read aloud |
| 3 | "রহিমকে ৫০০ টাকা পাঠাও" → "রহিম উদ্দিন" → "হ্যাঁ" | Asks which রহিম, reads the draft back, checks it's you, then shows a success card. Balance ৳১১,৯৫০.৭৫ |
| 4 | "আমার নম্বরে ১০০ টাকা রিচার্জ করো" → "হ্যাঁ" | Reads back number and operator, checks it's you, success. Balance ৳১১,৮৫০.৭৫ |
| 5 | "স্ক্যান QR খোলো", then scan `docs/demo-qr.png` | Pre-filled ৳২৫০ payment to সুমি. Tap কনফার্ম, or turn on the mic and say "হ্যাঁ" |
| 6 | "GrokBot কানেক্ট করো" → "হ্যাঁ" | Consent card, checks it's you, then connected (mocked) |
| 7 | "সেটিংসে যাও", then "ইংরেজিতে কথা বলো" | Opens Settings, then the app and voice switch to English |

After a question the mic reopens by itself, so there is no need to tap it again.

## Fraud protection

Before every payment the app asks the backend in [`backend/`](backend/) what is known about the receiver, and speaks the warning before asking for a yes.

| Result | When | What the user gets |
|---|---|---|
| Safe | Nothing notable | No extra words |
| Caution | 2+ people reported the number, money came to it from flagged accounts, or the payment is unusual for this user | A spoken warning with the reason |
| Danger | 5+ reports, flagged by an analyst, or very unusual | A warning, then a **second yes** before the identity check |
| Blocked | An analyst froze the account | The payment is refused, with the reason |

Try sending ৳500 to these made-up numbers:

| Number | Result |
|---|---|
| 01740000301 | Caution: 3 reports |
| 01640000304 | Caution: received money from flagged accounts |
| 01840000302 | Danger: flagged, 7 reports |
| 01940000303 | Blocked |
| 01799999999, with ৳9,000 | Caution: unusual amount, new number |

Users can also ask "০১৭৪০০০০৩০১ নম্বরটা কি নিরাপদ?", say "এই নম্বরের নামে অভিযোগ করো", or report from a transaction's details. If the backend can't be reached, the app says the check didn't work and still lets the user decide.

### Run the server yourself

The team's copy is at `https://omnipay-vigil.onrender.com`. To run one on your computer (needs Docker):
```bash
cd backend
./make-env.sh               # creates backend/.env; add your GEMINI_API_KEY to it
docker compose up -d --build
echo 'BACKEND_URL=http://localhost:8000' >> ../local.properties
adb reverse tcp:8000 tcp:8000   # lets a USB phone or emulator reach this computer; repeat after reconnecting
```
Then rebuild the debug app; release builds only accept `https`. The API, analyst tools, hosting and model are described in [`backend/README.md`](backend/README.md).

## How money is protected

`security/DraftManager.kt` is the only code path that moves money, for voice and manual flows alike. In order, it requires:
1. a live draft (2-minute expiry) within the limits (৳২৫,০০০ per transaction, recharge ৳২০–১,০০০, never above the balance);
2. a fraud check that isn't "blocked" (and for "danger", two separate yeses);
3. an explicit yes. It is tapped, or detected in code by `agent/Affirmation.kt`, never judged by the model. It can't come from the same utterance that created the draft;
4. a passed identity check on the server (face, fingerprint or PIN), after which the draft is checked again.

Read-backs and success messages are built from the draft, not from model text. The model also can't reach the fake-biometrics switch.

## Code map

| Path | What |
|---|---|
| `agent/` | Assistant client, 5-round orchestrator, tool declarations and `ToolExecutor`, system prompt, offline fallback |
| `security/` | `DraftManager`, `Identity` (face, fingerprint and PIN), `FraudShield` (fraud checks) |
| `net/` | `Backend`: the server connection and this install's token |
| `kyc/` | Reading the NID, the face scan, face matching |
| `voice/` | `SpeechRecognizer` and `TextToSpeech` wrappers |
| `data/` | Room, DataStore, repositories, seed data |
| `navigation/`, `ui/` | Nav graph, screens, components, theme |
| `OmniPayApp.kt` | Manual DI (`AppContainer`) |
| `/backend` | Server: accounts and identity, Gemini access, fraud checks. FastAPI, Postgres, scikit-learn |

- **Design:** Material 3 Expressive. The choices and the shared components are in [`docs/design.md`](docs/design.md).
- **Theme:** `ui/theme/Color.kt` is generated. To change it, replace `docs/material-theme.json` and run `python3 tools/generate_theme.py`.
- **Copy:** strings sit next to their use as `tr("বাংলা", "English")`, so the language switches instantly and speech shares the same text.
- **Adding a tool:** declare it in `ToolDeclarations` and add a handler in `ToolExecutor`. A test fails if the two don't match.
- **Agent logos:** add `agent_grokbot.png` and `agent_openai_dots.png` to `res/drawable/`. They are picked up automatically.
- **Live agent test:** `OMNIPAY_LIVE=1 ./gradlew testDebugUnitTest --tests '*LiveGemini*' -i` runs the voice commands above, as text, against the real server and Gemini. It is skipped otherwise.

## Releases

Versions follow [semantic versioning](https://semver.org): new features raise the middle number, fixes the last one, and 1.0.0 will be the first version for real users. [`CHANGELOG.md`](CHANGELOG.md) lists the changes.

1. Set `omnipay.version` in `gradle.properties`. It is the only place: the app's version name and code, the tag and the file name come from it.
2. Add a section for it to `CHANGELOG.md`. It becomes the release notes.
3. Check that this README, `docs/` and `backend/README.md` still match the app, including the limitations below.
4. Commit, push, then run `tools/release.sh`. It runs the tests, builds and signs the APK, checks it for secrets, tags the commit and publishes the release.

Signing needs `release.keystore` and `keystore.properties` in the project root (git-ignored; ask a teammate). **Keep a backup.** Without that keystore, nobody can install an update over an existing install.

## Known limitations and next steps

- The server knows which account a phone is logged in to, but not whether the caller is really our app, so its limits are what prevents misuse. **Next:** Play Integrity.
- A good video of the owner can fool the face check, and nobody proves that a mobile number is theirs. See [`docs/identity.md`](docs/identity.md#weak-points). **Next:** the PIN or fingerprint for larger payments, and an SMS code at sign-up.
- Speech and the face check still need proper testing on real phones, with real users.
- The team's Gemini key is on Google's free plan: 15 requests a minute for all users together, and one command takes one to three. Over that, the larger models are tried, then the app falls back to simple commands. Google may also use free-plan requests to improve its products. **Next:** turn on billing before more than a few people use it at once.
- The server is on a free plan that sleeps after 15 minutes without traffic. An uptime monitor keeps the team's copy awake. If it does sleep, it takes about half a minute to start, and until then nobody can log in.
- Response time depends on Gemini's load (about 1–9 s in our tests). Overloaded models fall back to larger ones.
- No wake word like "Alexa". It would keep the mic on all the time, and Android has no Bangla one to build on. Holding volume-up does the same job.
- Agent links (GrokBot, OpenAI Dots) are mocked. **Next:** real integrations with scoped tokens.
- Account Health, Credit, Import Credit Data and Bill Payment are "শীঘ্রই আসছে" screens. **Next:** alternative-data credit scoring.
- The app locks at launch, on log-out and when told to ("অ্যাপ লক করো"), but not yet after time in the background.
- Balances still live on the phone, so the app enforces the fraud result. A real ledger must enforce it on the server.
- NIDs aren't checked against the government database, and the card's photo isn't compared with the person. **Next:** an approved eKYC provider.
- Every account starts with the same sample balance and history. The hotline number is fake.

## License

[MIT](LICENSE) © 2026 team **JU_MergeConflict**.

The bundled fonts (Anek Bangla, Hind Siliguri, Plus Jakarta Sans) are not covered by MIT. They use the SIL Open Font License 1.1; see [`docs/font-licenses/`](docs/font-licenses/).

The face recognition model is MIT © 2019 syaringan357; see [`docs/model-licenses/`](docs/model-licenses/).

The fraud backend is adapted from [Vigil](https://github.com/A7reus/Vigil), MIT © 2026 Anindya Saha, Md. Muktadirul Haque Maruf and Twaha Rahman; see [`backend/LICENSE`](backend/LICENSE).
