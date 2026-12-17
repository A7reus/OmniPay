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
   ```
3. Build and test:
   ```bash
   ./gradlew assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
   ./gradlew test
   ```

> **API key warning.** The key is compiled into the APK, and anyone with the APK can extract it. That is acceptable for an MVP demo only. Production must send LLM calls through a backend that holds the key. Rotate the key after the demo.

Without a key, or offline, the app still runs. Balance, recent transactions and navigation work through a small keyword fallback.

## Run on a real phone (recommended)

Use a real phone for speech, fingerprint or face, and the camera. Enable USB debugging, then run `./gradlew installDebug`.

Before the demo:
- **Screen lock:** set a PIN and enrol a fingerprint or face. OmniPay won't unlock or pay without one.
- **Bangla speech-to-text:** install or update the Google app and *Speech Recognition & Synthesis*. For offline use, open the phone's settings → *Google voice typing* → *Offline speech recognition* → add **বাংলা (বাংলাদেশ)**. Menu names vary by phone.
- **Bangla text-to-speech:** settings → *Text-to-speech output* → Google engine → install voice data → Bangla.

## Demo on this PC over Google Meet (Linux)

```bash
./tools/demo-emulator.sh --reset   # opens the phone, installs the APK from dist/ or your own debug build, resets data to Bangla and ৳১২,৪৫০.৭৫
```

Needs the `omnipay` AVD (phone PIN `1234`) and PipeWire. In Meet, share the **Android Emulator** window and pick the microphone **OmniPay-Meet-Mic**, which carries your voice and the phone's. Wear headphones. Run `./tools/meet-audio.sh off` afterwards.

On an **emulator**, use the keyboard button in the assistant, turn on *Fake biometrics* (unlock screen or Settings, debug builds only), and use *গ্যালারি থেকে নিন* on the QR screen.

## Mentor demo script

Reset first: Settings → **ডেমো ডেটা রিসেট** (balance ৳১২,৪৫০.৭৫). Open `docs/demo-qr.png` on a laptop screen.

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

## How money is protected

`security/DraftManager.kt` is the only code path that moves money, for voice and manual flows alike. In order, it requires:
1. a live draft (2-minute expiry) within the limits (৳২৫,০০০ per transaction, recharge ৳২০–১,০০০, never above the balance);
2. an explicit yes. It is tapped, or detected in code by `agent/Affirmation.kt`, never judged by the model. It can't come from the same utterance that created the draft;
3. a passed `BiometricPrompt`, after which the draft is checked again.

Read-backs and success messages are built from the draft, not from model text. The model also can't reach the fake-biometrics switch.

## Code map

| Path | What |
|---|---|
| `agent/` | Gemini client, 5-round orchestrator, tool declarations and `ToolExecutor`, system prompt, offline fallback |
| `security/` | `DraftManager`, biometrics |
| `voice/` | `SpeechRecognizer` and `TextToSpeech` wrappers |
| `data/` | Room, DataStore, repositories, seed data |
| `navigation/`, `ui/` | Nav graph, screens, components, theme |
| `OmniPayApp.kt` | Manual DI (`AppContainer`) |

- **Theme:** `ui/theme/Color.kt` is generated. To change it, replace `docs/material-theme.json` and run `python3 tools/generate_theme.py`.
- **Copy:** strings sit next to their use as `tr("বাংলা", "English")`, so the language switches instantly and speech shares the same text.
- **Adding a tool:** declare it in `ToolDeclarations` and add a handler in `ToolExecutor`. A test fails if the two don't match.
- **Agent logos:** add `agent_grokbot.png` and `agent_openai_dots.png` to `res/drawable/`. They are picked up automatically.
- **Live agent test:** `OMNIPAY_LIVE=1 ./gradlew testDebugUnitTest --tests '*LiveGemini*' -i` runs the demo script against the real API. It is skipped otherwise.

## Known limitations and next steps

- The Gemini key is in the app. **Next:** a backend proxy with auth and rate limits.
- Response time depends on Gemini's load (about 1–9 s in our tests). Overloaded models fall back to larger ones.
- No wake word. The user taps the mic to start.
- Agent links (GrokBot, OpenAI Dots) are mocked. **Next:** real integrations with scoped tokens.
- Account Health, Credit, Import Credit Data and Bill Payment are "শীঘ্রই আসছে" screens. **Next:** fraud detection and alternative-data credit scoring.
- The app locks at launch and on log-out, but not yet after time in the background.
- One demo account, with no registration or KYC. The hotline number is fake.

## License

[MIT](LICENSE) © 2026 team **JU_MergeConflict**.

The bundled fonts (Anek Bangla, Hind Siliguri, Plus Jakarta Sans) are not covered by MIT. They use the SIL Open Font License 1.1; see [`docs/font-licenses/`](docs/font-licenses/).
