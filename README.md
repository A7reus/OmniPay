# OmniPay MVP

**কথা বলেই ব্যাংকিং, AI এজেন্টের সাথে.** An AI-powered, voice-first, agentic mobile banking app for Bangladesh, by team **JU_MergeConflict**.

Android · Kotlin · Jetpack Compose · Gemini function calling · native Android speech. All money and data are mocked on the device.

## Setup

1. Install the current stable **Android Studio** (it must support Android Gradle Plugin 9.5) and JDK 17 or newer. Gradle downloads the rest, including SDK platform 37.2.
2. `git clone https://github.com/A7reus/OmniPay.git`, then create `local.properties` in the project root (git-ignored):
   ```properties
   sdk.dir=/path/to/Android/Sdk
   GEMINI_API_KEY=your-key-from-aistudio.google.com
   # optional, default gemini-3.5-flash-lite
   GEMINI_MODEL=gemini-3.8-flash
   # optional: the fraud backend, see "Fraud protection". Leave out to run without it
   VIGIL_URL=http://localhost:8000
   VIGIL_APP_KEY=same-value-as-in-backend/.env
   ```
3. Build and test:
   ```bash
   ./gradlew assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
   ./gradlew assembleDebug -Pabi=arm64-v8a,armeabi-v7a   # smaller, phones only (no emulator)
   ./gradlew test
   ```

> **API key warning.** The key is compiled into the APK, and anyone with the APK can extract it. That is acceptable for an MVP demo only. Production must send LLM calls through a backend that holds the key. Rotate the key after the demo.

Without a key, or offline, the app still runs. Balance, recent transactions and navigation work through a small keyword fallback.

## Run on a real phone (recommended)

Use a real phone for speech, fingerprint or face, and the camera. Enable USB debugging, then run `./gradlew installDebug`.

Before you start:
- **Screen lock:** set a PIN and enrol a fingerprint or face. OmniPay won't unlock or pay without one.
- **Bangla speech-to-text:** install or update the Google app and *Speech Recognition & Synthesis*. For offline use, open the phone's settings → *Google voice typing* → *Offline speech recognition* → add **বাংলা (বাংলাদেশ)**. Menu names vary by phone.
- **Bangla text-to-speech:** settings → *Text-to-speech output* → Google engine → install voice data → Bangla.

On an **emulator**, use the keyboard button in the assistant, turn on *Fake biometrics* (unlock screen or Settings, debug builds only), and use *গ্যালারি থেকে নিন* on the QR screen.

## Sign up and log in

Works by touch, keyboard or voice, in Bangla or English. Every step is read aloud, and the accessibility switch is on the first screen.

**Sign up:** consent → mobile number → NID scan → check the details → face scan → activate with the phone's lock.
**Log in:** the app recognises your face when it opens and goes straight to Home. If it can't, it asks for the phone's fingerprint, face or PIN. After logging out, use your face or your mobile number plus the phone's lock.

- The NID scan takes the picture by itself, says what to fix, and turns on the flash in the dark. Anyone who can't scan can type or say the details.
- The face scan gives directions such as "move the phone up a little", and any gesture can be swapped.
- There is no OmniPay PIN or OTP, because the app promises never to ask for one.
- Of the NID, only the last 4 digits are kept. The face is kept as encrypted numbers, on the phone only.
- The account lives on this phone. On a new phone, sign up again.
- A spoken NID number goes through the phone's speech service, which may be online. Typing or scanning keeps it on the phone.

Debug builds also have **open the demo account, no NID** on the first screen: the sample user 01710000000, for demos and emulators. How face login works and how accurate it is: [`docs/face-login.md`](docs/face-login.md).

## Try these voice commands

Open the demo account (above) so the numbers match. Reset first: Settings → **ডেমো ডেটা রিসেট** (balance ৳১২,৪৫০.৭৫). Open `docs/demo-qr.png` on another screen.

| # | Say | Expected |
|---|---|---|
| 1 | "OmniPay, আমার ব্যালান্স কত?" | Speaks ৳১২,৪৫০.৭৫ and shows a balance card |
| 2 | "আমার লাস্ট ট্রানজেকশনগুলো দেখাও" | A list card, with the latest ones read aloud |
| 3 | "রহিমকে ৫০০ টাকা পাঠাও" → "রহিম উদ্দিন" → "হ্যাঁ" | Asks which রহিম, reads the draft back, asks for biometrics, then shows a success card. Balance ৳১১,৯৫০.৭৫ |
| 4 | "আমার নম্বরে ১০০ টাকা রিচার্জ করো" → "হ্যাঁ" | Reads back number and operator, biometrics, success. Balance ৳১১,৮৫০.৭৫ |
| 5 | "স্ক্যান QR খোলো", then scan `docs/demo-qr.png` | Pre-filled ৳২৫০ payment to সুমি. Tap কনফার্ম, or tap the mic and say "হ্যাঁ" |
| 6 | "GrokBot কানেক্ট করো" → "হ্যাঁ" | Consent card, biometrics, then connected (mocked) |
| 7 | "সেটিংসে যাও", then "ইংরেজিতে কথা বলো" | Opens Settings, then the app and voice switch to English |

After a question the mic reopens by itself, so there is no need to tap it again.

## Fraud protection

Before every payment the app asks the backend in [`backend/`](backend/) what is known about the receiver, and speaks the warning before asking for a yes.

| Result | When | What the user gets |
|---|---|---|
| Safe | Nothing notable | No extra words |
| Caution | 2+ people reported the number, money came to it from flagged accounts, or the payment is unusual for this user | A spoken warning with the reason |
| Danger | 5+ reports, flagged by an analyst, or very unusual | A warning, then a **second yes** before the fingerprint |
| Blocked | An analyst froze the account | The payment is refused, with the reason |

The team's copy is hosted at `https://omnipay-vigil.onrender.com`. To use it, put that address in `VIGIL_URL` and ask a teammate for `VIGIL_APP_KEY`.

To run your own on this computer (needs Docker):
```bash
cd backend
./make-env.sh               # creates backend/.env with random keys
docker compose up -d --build
grep VIGIL_APP_KEY .env     # copy this line into ../local.properties, with VIGIL_URL=http://localhost:8000
adb reverse tcp:8000 tcp:8000   # lets a USB phone or emulator reach this computer; repeat after reconnecting
```
Then rebuild the app. Try sending ৳500 to these made-up numbers:

| Number | Result |
|---|---|
| 01740000301 | Caution: 3 reports |
| 01640000304 | Caution: received money from flagged accounts |
| 01840000302 | Danger: flagged, 7 reports |
| 01940000303 | Blocked |
| 01799999999, with ৳9,000 | Caution: unusual amount, new number |

Users can also ask "০১৭৪০০০০৩০১ নম্বরটা কি নিরাপদ?", say "এই নম্বরের নামে অভিযোগ করো", or report from a transaction's details. If the backend can't be reached, the app says the check didn't work and still lets the user decide. The API, analyst tools, hosting and model are described in [`backend/README.md`](backend/README.md).

## How money is protected

`security/DraftManager.kt` is the only code path that moves money, for voice and manual flows alike. In order, it requires:
1. a live draft (2-minute expiry) within the limits (৳২৫,০০০ per transaction, recharge ৳২০–১,০০০, never above the balance);
2. a fraud check that isn't "blocked" (and for "danger", two separate yeses);
3. an explicit yes. It is tapped, or detected in code by `agent/Affirmation.kt`, never judged by the model. It can't come from the same utterance that created the draft;
4. a passed `BiometricPrompt`, after which the draft is checked again.

Read-backs and success messages are built from the draft, not from model text. The model also can't reach the fake-biometrics switch.

## Code map

| Path | What |
|---|---|
| `agent/` | Gemini client, 5-round orchestrator, tool declarations and `ToolExecutor`, system prompt, offline fallback |
| `security/` | `DraftManager`, biometrics, `FraudShield` (backend client), `FaceVault` |
| `kyc/` | Reading the NID, the face scan, face matching |
| `voice/` | `SpeechRecognizer` and `TextToSpeech` wrappers |
| `data/` | Room, DataStore, repositories, seed data |
| `navigation/`, `ui/` | Nav graph, screens, components, theme |
| `OmniPayApp.kt` | Manual DI (`AppContainer`) |
| `/backend` | Fraud service: FastAPI, Postgres, scikit-learn |

- **Theme:** `ui/theme/Color.kt` is generated. To change it, replace `docs/material-theme.json` and run `python3 tools/generate_theme.py`.
- **Copy:** strings sit next to their use as `tr("বাংলা", "English")`, so the language switches instantly and speech shares the same text.
- **Adding a tool:** declare it in `ToolDeclarations` and add a handler in `ToolExecutor`. A test fails if the two don't match.
- **Agent logos:** add `agent_grokbot.png` and `agent_openai_dots.png` to `res/drawable/`. They are picked up automatically.
- **Live agent test:** `OMNIPAY_LIVE=1 ./gradlew testDebugUnitTest --tests '*LiveGemini*' -i` runs the voice commands above, as text, against the real API. It is skipped otherwise.

## Known limitations and next steps

- The Gemini key is in the app. **Next:** a backend proxy with auth and rate limits.
- Response time depends on Gemini's load (about 1–9 s in our tests). Overloaded models fall back to larger ones.
- No wake word. The user taps the mic to start.
- Agent links (GrokBot, OpenAI Dots) are mocked. **Next:** real integrations with scoped tokens.
- Account Health, Credit, Import Credit Data and Bill Payment are "শীঘ্রই আসছে" screens. **Next:** alternative-data credit scoring.
- The app locks at launch and on log-out, but not yet after time in the background.
- Balances still live on the phone, so the app enforces the fraud result. A real ledger must enforce it on the server.
- NIDs aren't checked against the government database, and the card's photo isn't compared with the person. **Next:** an approved eKYC provider.
- Accounts live on one phone, and each starts with the same sample balance and history. The hotline number is fake.

## License

[MIT](LICENSE) © 2026 team **JU_MergeConflict**.

The bundled fonts (Anek Bangla, Hind Siliguri, Plus Jakarta Sans) are not covered by MIT. They use the SIL Open Font License 1.1; see [`docs/font-licenses/`](docs/font-licenses/).

The face recognition model is MIT © 2019 syaringan357; see [`docs/model-licenses/`](docs/model-licenses/).

The fraud backend is adapted from [Vigil](https://github.com/A7reus/Vigil), MIT © 2026 Anindya Saha, Md. Muktadirul Haque Maruf and Twaha Rahman; see [`backend/LICENSE`](backend/LICENSE).
