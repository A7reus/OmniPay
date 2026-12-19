# OmniPay

**কথা বলেই ব্যাংকিং, AI এজেন্টের সাথে.** An AI-powered, voice-first, agentic mobile banking app for Bangladesh, by team **JU_MergeConflict**.

Android · Kotlin · Jetpack Compose · Gemini function calling · native Android speech · FastAPI server. Accounts, identity checks, balances and payments are all on the server. The money itself is not real yet.

## Install

Download the APK from [**Releases**](https://github.com/A7reus/OmniPay/releases/latest) on an Android 8.0+ phone and open it. Android asks you to allow installs from your browser. Nothing needs to be set up: the app talks to the team's server, so it needs internet to sign up, log in and open.

**Updating:** install the new APK over the old one. From 0.5.0 the balance is on the server, so everyone should update: older versions still show their own copy. Accounts made in 0.2.0 have to sign up again. What changed in each version is in [`CHANGELOG.md`](CHANGELOG.md).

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

The app needs the server to open and to pay. If the connection drops while it is open, it shows the last known balance and says so. If Gemini is busy or out of quota, the server asks Groq instead. If neither answers, simple commands such as balance, recent transactions and navigation still work.

## No secrets in the app

Anyone can unpack an APK, so nothing secret may go into it.

- The **Gemini and Groq keys** are only on the server. The app sends the conversation to the server, which calls Gemini, or Groq when Gemini can't answer.
- **Firebase** (for push notifications) has no settings file in the app. The app gets its public Firebase settings from the server when it starts, and the server alone holds the key that sends messages.
- Each install asks the server for **its own random token** the first time it runs, and keeps it encrypted. The server stores only a hash of it.
- The token tells installs apart. It doesn't prove that the caller is really the app. Who the user is gets proven by face, fingerprint or PIN, which ties the token to their account. The assistant only answers a phone that is logged in: 400 AI requests a day for each account, 600 for each internet address, 4,000 for everyone.

## Run on a real phone (recommended)

Use a real phone for speech, fingerprint or face, and the camera. Enable USB debugging, then run `./gradlew installDebug`.

Before you start:
- **Fingerprint (optional):** add a finger in the phone's settings to try it. The phone's own screen lock isn't used.
- **Bangla speech-to-text:** install or update the Google app and *Speech Recognition & Synthesis*. For offline use, open the phone's settings → *Google voice typing* → *Offline speech recognition* → add **বাংলা (বাংলাদেশ)**. Menu names vary by phone.
- **Bangla text-to-speech:** settings → *Text-to-speech output* → Google engine → install voice data → Bangla.

On an **emulator**, tap *DEBUG: trust this SIM* when OmniPay checks the SIM (its SIM has a US number), use the keyboard button in the assistant, open the demo account (debug builds only; it skips the identity check), and use *গ্যালারি থেকে নিন* on the QR screen.

## Sign up and log in

Works by touch, keyboard or voice, in Bangla or English. Every step is read aloud.

**OmniPay only works with the SIM of your account's number in the phone.** Without any SIM, nothing opens. At sign-up and login the phone shows that it has the SIM for the number you gave: if Android doesn't say the SIM's number, OmniPay sends one silent message from the phone to that number and waits for it to come back. Take the SIM out, or put another one in, and the app locks until it is back. More in [`docs/identity.md`](docs/identity.md#the-sim).

**Sign up:** consent → voice assistant, yes or no → contrast, motion and colours → mobile number → that number's SIM → NID scan → check the details → face scan → OmniPay PIN → fingerprint (optional).
**Open the app:** it recognises your face and goes straight to Home. If it can't, use your OmniPay PIN, or your fingerprint if you set it up. The same check approves payments, and logs you in on any phone with your mobile number. From ৳5,000, a face alone isn't enough: the payment needs the PIN or fingerprint. **Changing how you get in** (the PIN, the face or the fingerprint) **or deleting the account needs the PIN or this phone's fingerprint**, never the face alone, so a photo or video of you can't take the account over. If you forget the PIN and have no fingerprint, the team has to reset the account.

The app locks again after two minutes in the background.

- The NID scan takes the picture by itself, says what to fix, and turns on the flash in the dark. Anyone who can't scan can type or say the details.
- The face scan gives directions such as "move the phone up a little", and any gesture can be swapped.
- The PIN is only typed on OmniPay's own keypad. The assistant never asks for it, and it is never taken from speech.
- Of the NID, only the last 4 digits are kept. The server keeps the face as encrypted numbers and the PIN as a protected hash. No pictures are sent.
- The account, its balance and its history are on the server, so they are the same on every phone. Each new account starts with the same sample balance and history.
- A spoken NID number goes through the phone's speech service, which may be online. Typing or scanning keeps it on the phone.
- If you allow the phone's contacts, only their numbers are sent to the server, to see which have OmniPay. The server doesn't keep them.
- If you allow the phone's rough location, it is only used on the phone, to list the nearest agents first. It is never sent anywhere.

Debug builds also have **open the demo account, no NID** on the first screen: the sample user 01710000000, for demos and emulators. Each install gets its own copy, which the server deletes after 30 days. Its money can't reach a real account.

How signing in works, how accurate the face check is, and its weak points: [`docs/identity.md`](docs/identity.md).

## Using it without looking at the screen

Nobody has to find a button, or read a message, before the voice works.

- **Hold volume-up** anywhere in the app, also during sign-up, to turn on the mic. A short press still changes the volume.
- **On first launch** OmniPay greets the user, explains that button, and turns on the mic by itself. Saying "ভয়েস গাইড" or "voice guide" turns on accessibility mode. It turns on by itself for people who use TalkBack.
- **In accessibility mode** the mic also opens after each greeting and each answer. Open the app, be recognised, and talk: no touch at all.
- Hands-free from outside the app: "Hey Google, open OmniPay".

Android itself asks for permission to use the microphone once, and that needs one tap. OmniPay says where to tap. The same goes for the SIM check: its screen is read aloud, "yes" moves it on, and OmniPay says where to tap for Android's permission questions.

**Not everyone wants a talking app.** Sign-up asks "Do you want the voice assistant?", by voice and on screen. With it off, OmniPay stays silent, the mic button becomes an **Ask** button for typing, and nothing opens the mic by itself. Asked by voice, the assistant checks with a yes or no before going quiet. Turn it back on in Settings → *Voice assistant*, by asking the assistant, or by **holding volume-up**, which works even with the voice off, so a blind user is never locked out. Accessibility mode always keeps the voice on.

**The assistant can do everything the buttons do.** Besides money, that includes:
- **Account:** change the name, turn the face or fingerprint on or off, scan the face again, change the PIN, log out, delete the account.
- **Settings:** the voice assistant itself, language, speech rate, contrast, colours, motion, accessibility mode, and on the demo account, starting over with the sample data. A real account can't start over: its loans and limits stay.
- **Notifications:** turn them on ("allow notifications").
- **Contacts:** allow OmniPay to read them ("allow contacts"), find people, and hear who has OmniPay.
- **Money requests and bills:** ask someone for money, hear who is asking you and pay or decline, pay any of the nine kinds of bill, and text someone that money is waiting for them.
- **Bank and cash:** add money from the sample bank account or card, send money to the bank, hear the nearest agents and whether they're open ("allow location" sorts them by distance), cash out and cash in, and get a sample remittance.
- **Credit and savings:** hear the credit score and why it is what it is, take a loan and repay it, open a DPS or an FDR, pay its instalments, hear what's in it and close it.
- **Shopping and giving:** hear what the store sells, buy tickets, game top-ups, vouchers and packs, hear the codes of what you bought, pay a web shop's checkout code, and give to a charity.
- **Everyday:** send to several people at once, set up, pay, skip or stop repeating payments, add favourites, hear the day's and month's limits, get a month's statement as a PDF, and hear the cashback offers.
- **AI agents:** hear and answer what Claude or another AI app is asking for, list and disconnect connected apps, and hear how to connect one.
- **Getting around:** open any screen, show or hide the balance on Home, pick a QR picture from the gallery, call support, open the phone's permission, voice and fingerprint settings.

Voice follows the same rules as touch. Deleting the account needs a yes and an identity check, and the PIN is typed, never spoken.

**Where the mic can't be used,** the volume-up key does the useful thing instead. While OmniPay checks who you are, it tries your face or fingerprint again. During the face scan, it gives you another gesture. In accessibility mode the camera permission is also asked for by itself.

Two things still need TalkBack or sight:
- **The PIN keypad,** because a PIN said out loud isn't secret. It's used at sign-up, when neither the face nor the fingerprint works, and for payments from ৳5,000 if no fingerprint is set up.
- **The phone's own screens,** such as the dialer, the photo picker and the settings. OmniPay can open them, but not press their buttons.

## Seeing it comfortably

These are offered during sign-up, by touch or voice, and are in Settings afterwards. The assistant can change them too.

- **Colour vision:** separate colours for red-weak (protanopia), green-weak (deuteranopia) and blue-weak (tritanopia) sight, and one that uses only light and dark (achromatopsia). Nothing is ever shown by colour alone.
- **Reduced motion:** nothing bounces, and screens fade instead of sliding. The phone's own "remove animations" setting does the same.
- **Contrast** in three steps, and **accessibility mode** for larger text.

**Notifications** tell you when an AI app is waiting for your approval, someone sends you money or asks you for some, or someone collects money you sent before they had OmniPay, even while OmniPay is closed. Android 13 and later ask first; OmniPay asks once after you log in, and you can turn them on later in Settings, on the AI agent page, or by saying "allow notifications".

**Your balance on Home is hidden** until you slide the handle across it (a tap works too), and again when you leave the app, so nobody can read it over your shoulder. Every other amount, in notifications, Activity and payments, is always shown. The assistant still answers in full when you ask.

## Try these voice commands

Open the demo account (above) so the numbers match. To start again: Settings → **ডেমো ডেটা রিসেট** (balance ৳১২,৪৫০.৭৫). Open `docs/demo-qr.png` on another screen.

| # | Say | Expected |
|---|---|---|
| 1 | "OmniPay, আমার ব্যালান্স কত?" | Speaks ৳১২,৪৫০.৭৫ and shows a balance card |
| 2 | "আমার লাস্ট ট্রানজেকশনগুলো দেখাও" | A list card, with the latest ones read aloud |
| 3 | "রহিমকে ৫০০ টাকা পাঠাও" → "রহিম উদ্দিন" → "হ্যাঁ" | Asks which রহিম, reads the draft back, checks it's you, then shows a success card. Balance ৳১১,৯৫০.৭৫ |
| 4 | "আমার নম্বরে ১০০ টাকা রিচার্জ করো" → "হ্যাঁ" | Reads back number and operator, checks it's you, success. Balance ৳১১,৮৫০.৭৫ |
| 5 | "স্ক্যান QR খোলো", then scan `docs/demo-qr.png` | Pre-filled ৳২৫০ payment to সুমি. Tap কনফার্ম, or turn on the mic and say "হ্যাঁ" |
| 6 | "Claude কীভাবে কানেক্ট করব?" | Opens the AI agents page and reads out how to connect (see [AI agents](#ai-agents)) |
| 7 | "কে কে টাকা চেয়েছে?" → "হ্যাঁ" → "হ্যাঁ" | আম্মু asked for ৳১,৫০০ for ওষুধ. The first yes makes the payment draft and reads it back, the second pays it after checking it's you |
| 8 | "বিদ্যুৎ বিল দাও, মিটার নম্বর ১২৩৪৫৬৭৮" → "হ্যাঁ" | Finds last month's bill with the sample company নদী বিদ্যুৎ, reads it back, pays it once. Next time "বিদ্যুৎ বিল দাও" is enough |
| 9 | "করিমের কাছে ২০০ টাকা চাও" → "হ্যাঁ" | Sends করিম a request; no money moves |
| 10 | "০১৭৮৮৮৮৮৮৮৮ নম্বরে ১০০ টাকা পাঠাও" → "হ্যাঁ", then "ওনাকে জানাও" | Says the number has no OmniPay and the money will wait 7 days, then opens Messages with an invitation. The demo's waiting money is never collected, so it comes back after 7 days |
| 11 | "করিম, ফাতেমা আর সুমিকে ১০০ টাকা করে পাঠাও" → "হ্যাঁ" | One read-back for all three, one yes, one identity check, then three payments. Balance down ৳৩০০ |
| 12 | "নিয়মিত পেমেন্টগুলো বলো" → "হ্যাঁ" → "হ্যাঁ" | The demo's rent of ৳৩,০০০ to নাসরিন আক্তার is due today. The first yes makes the payment draft, the second pays it after checking it's you; the next one is due in a month |
| 13 | "আমার লিমিট কত বাকি?" | What's left to send, pay and recharge today and this month |
| 14 | "গত মাসের স্টেটমেন্ট দাও" | Says the month's totals, then opens a PDF of it to save or share |
| 15 | "চট্টগ্রামের বাসের টিকিট কী আছে?", then "নন-এসিটা, দুটো সিট" → "হ্যাঁ" | Lists the sample buses, orders two seats on সোনার তরী পরিবহন, reads it back, then says the ticket number (PNR) one character at a time. Balance down ৳১,৩৬০, then ৳২৫ cashback |
| 16 | "আশার আলো ফাউন্ডেশনে ১০০ টাকা দান করো" → "হ্যাঁ" | Reads the donation back, then thanks you; the receipt is in Notifications |
| 17 | Open the [web shop](https://omnipay-vigil.onrender.com/shop) on a computer, pick something, scan its QR | A purchase of exactly that order. The shop's page says "Paid" by itself |
| 18 | "আমার ক্রেডিট স্কোর কত?" | Says the score out of ৯০০ (the demo account starts in the 500s, "মোটামুটি"), that up to ৳৫,০০০ can be borrowed, and how to raise it |
| 19 | "৫০০০ টাকা লোন নেব ৩ মাসের জন্য" → "হ্যাঁ" | Reads back the total of ৳৫,১১২.৫০ at ৳১,৭০৪.১৭ a month, checks it's you, then the loan arrives. Balance up ৳৫,০০০. "পুরো লোন শোধ করো" pays it back for less, since only one month has started |
| 20 | "মাসে ১০০০ টাকার ডিপিএস খুলব ১২ মাসের জন্য" → "হ্যাঁ" | Reads back the DPS and what it pays at the end, then takes the first ৳১,০০০. Each later instalment is asked for ("ডিপিএস-এর কিস্তি দাও") |
| 21 | "সেটিংসে যাও", then "ইংরেজিতে কথা বলো" | Opens Settings, then the app and voice switch to English |

After a question the mic reopens by itself, so there is no need to tap it again.

## Who you can pay

People come from **the phone's own contacts**. OmniPay asks for them on the Send money screen, or when you say "allow contacts", and says first why. Each contact shows whether it has an OmniPay account. The demo account also has its sample contacts.

**Money can go to any number.** If the number has no OmniPay account, OmniPay says so before you confirm: the money leaves your balance and **waits 7 days** for them to sign up with that number. They get it the moment they do, and you get a notification. If they don't, it comes back to you. After sending, "Tell them by SMS" (or saying "ওনাকে জানাও") opens your messages app with an invitation and a download link; you press send, from your own SIM. Up to 10 payments can wait at once. Money requests and AI apps only work with OmniPay accounts.

## Requests and bills

- **Request money** (Home → টাকা চান, or "রহিমের কাছে ৫০০ টাকা চাও"): pick an OmniPay contact or number, the amount and, if you like, what it's for. Nothing moves; they see it on their Home screen and in a notification, and can pay or decline it (declining asks first, as it can't be undone). Requests last 7 days, and you can cancel yours. When someone asks you, Home shows it under the balance and reads it out; paying goes through the same read-back, fraud check, yes and identity check as any payment, for exactly the amount asked.
- **Bill payment** (Home → বিল পেমেন্ট, or "গ্যাস বিল দাও"): electricity, gas, water, internet, school fees, municipal tax, insurance, microfinance instalments and cable TV, with **nine made-up sample companies**. Enter the meter or customer number once; OmniPay finds last month's bill, reads it back and pays it, and remembers the number for next time. Each month's bill can be paid once. The server decides the amount, not the app.

## Everyday payments

All of these are under Home → **আরও** (More) → **সব সেবা** (All services), and each can be asked for by voice.

- **Group send** ("রহিম আর করিমকে ৫০০ টাকা করে পাঠাও"): 2 to 7 people, the same amount or one each. It's read back once and needs one yes and one identity check, which the server ties to every payment of the group; the face alone isn't enough when they add up to ৳5,000. Each person still gets their own fraud check, and if one payment is refused the others still go, and OmniPay says who was missed.
- **Repeating payments** ("প্রতি মাসের ১ তারিখে আম্মুকে ২০০০ টাকা"): every month (on day 1–28) or every week. **They never pay by themselves.** On the day, OmniPay sends a notification, shows it on Home and offers to pay it; it then goes like any payment, with a read-back, a yes and an identity check, and the next date moves on. You can also skip one date, or stop it. The demo account starts with its rent due today.
- **Favourites** (প্রিয়): added after a payment, or by voice. They come first when choosing whom to pay, with a star.
- **Limits:** each day and each month has a limit for sending (৳50,000 a day, ৳3,00,000 a month, 50 payments a day), paying (shops, bills: ৳1,00,000 / ৳5,00,000), recharging (৳10,000 / ৳50,000), adding money and sending to the bank (৳50,000 / ৳3,00,000 each), cash out (৳25,000 / ৳1,50,000) and cash in (৳30,000 / ৳2,00,000), on top of ৳25,000 per payment. Days and months are in Bangladesh time. The Limits screen and "লিমিট কত?" say what's left; the server refuses anything over before asking for a yes.
- **Statements:** any of the last 12 months, from Activity → **স্টেটমেন্ট** or by voice. The server adds up the month (opening and closing balance, money in and out) and the app makes an A4 PDF in the app's language to save, print or send.
- **Cashback offers:** 10% back on a bill of ৳200 or more (up to ৳50, once a month), ৳10 back on a recharge of ৳100 or more (once a day), and ৳25 back on a shop payment or store purchase of ৳500 or more (once a month). It comes by itself right after the payment, as a "ক্যাশব্যাক" entry and a notification. The offers are samples, like the money.

## AI agents

OmniPay has an **MCP server**, so Claude and other AI apps can work for you: check your balance, look through your history, and ask to send money or recharge. They can only *ask*. Each connection and each payment needs **your yes in the app, then your face or fingerprint** (never the PIN; from ৳5,000 only the fingerprint).

- **Connect:** in the AI app, add a custom connector with the address on OmniPay's *AI agent* page (copy and share buttons there), type your mobile number on the page it opens, check that the 4-digit code matches the one OmniPay reads out, and approve.
- **Approve:** while OmniPay is open, a request pops up in the assistant and is read aloud, warnings first. Say "yes", "okay" or "no", or tap. The AI app is told the result. While OmniPay is closed, a **notification** says an AI app is waiting; tap it to open OmniPay and answer there. Nothing can be approved from the notification itself.
- **Disconnect** any connected app on the same page, or by asking the assistant.

How to connect Claude, Claude Code or MCP Inspector, what each permission allows, and the safety rules: [`docs/agents.md`](docs/agents.md).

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

Users can also ask "০১৭৪০০০০৩০১ নম্বরটা কি নিরাপদ?", say "এই নম্বরের নামে অভিযোগ করো", or report from a transaction's details. If the server can't be reached there is no check, so there is no payment.

### Run the server yourself

The team's copy is at `https://omnipay-vigil.onrender.com`. To run one on your computer (needs Docker):
```bash
cd backend
./make-env.sh               # creates backend/.env; add GEMINI_API_KEY (and optionally GROQ_API_KEY, FIREBASE_*) to it
docker compose up -d --build
echo 'BACKEND_URL=http://localhost:8000' >> ../local.properties
adb reverse tcp:8000 tcp:8000   # lets a USB phone or emulator reach this computer; repeat after reconnecting
```
Then rebuild the debug app; release builds only accept `https`. The API, analyst tools, hosting and model are described in [`backend/README.md`](backend/README.md).

## Shopping and giving

Under Home → **আরও** (More), in All services, and by voice. All sellers, goods and charities are made up, and the money is demo money.

- **Store** (স্টোর): bus and train tickets, cinema tickets, game top-ups (to a player ID), gift vouchers, and internet and minute packs (to any number), from seven sample sellers. Choosing one makes an order the server holds for 10 minutes, at the server's price; paying it is a purchase with the usual read-back, fraud check, yes and identity check. Afterwards OmniPay says the ticket number (PNR), voucher code or reference one character at a time, so it can be written down, and keeps it in **আমার কেনাকাটা** (My purchases) and on the payment in Activity. Each order can be paid once. A purchase of ৳500 or more gets the ৳25 shop cashback.
- **Pay with OmniPay on a website:** the server has a sample web shop at [`/shop`](https://omnipay-vigil.onrender.com/shop). Its checkout shows a QR code and, on a phone, a "Pay with OmniPay" button that opens the app (`omnipay://pay?…&ref=order:<id>`). Either way OmniPay pays exactly that order, for its own amount, whatever the code says; the page notices the payment by itself. A checkout lasts 30 minutes.
- **Donations** (দান): four sample charities, from ৳10. A donation is read back and confirmed like any payment, and the thank-you notification has the receipt number.

AI apps connected over MCP can't buy or donate.

## Money in and out

Under Home → **আরও** (More) and All services → **ব্যাংক আর নগদ** (Bank and cash), and by voice. The bank (কদম ব্যাংক, Kadam Bank), the agent shops and the money transfer companies are made up, and the money is demo money.

- **Add money** (অ্যাড মানি, "কার্ড থেকে ৫০০০ টাকা অ্যাড মানি করো"): every account has its own sample bank account and debit card at Kadam Bank, with ৳1,00,000 in it. Choose the account or the card and the amount; it's read back and confirmed with a yes and an identity check like a payment, because it is the owner's money too. The wallet's balance doesn't matter, the bank's does.
- **Transfer to bank** (ব্যাংকে পাঠান, "ব্যাংকে ২০০০ টাকা পাঠাও"): from the wallet to that bank account, the same way.
- **Cash out** (ক্যাশ আউট, "কাছের এজেন্ট থেকে ১০০০ টাকা ক্যাশ আউট করো"): choose one of ten sample agent shops and the amount. The read-back says the 1.5% charge and the total before the yes, and the charge is its own line in Activity. By voice, "nearest" means the nearest shop that is open now. A closed shop can't be used, and two of the ten (in Farmgate and Chattogram) are open day and night.
- **Cash in** (ক্যাশ ইন): really, you hand an agent cash and they send it to your OmniPay. Here you choose a sample agent that is open and the amount (from ৳50); it is read back, you tap Confirm, and it arrives. Money only comes in, so there is no identity check.
- **Nearby agents** (কাছের এজেন্ট, "কাছের এজেন্ট কোথায়"): each shop's area, distance, hours and whether it is open now; tap one to see it in the phone's map app. With the phone's rough location allowed ("allow location"), the nearest come first. The location is only used on the phone.
- **Remittance** (রেমিট্যান্স): three sample companies in Dubai, Kuala Lumpur and Riyadh, with sample rates. Once a day a sample relative sends money home, and the government's 2.5% incentive comes on top as its own entry.

AI apps connected over MCP can't add money, send to the bank or cash out.

## Credit and savings

The **ক্রেডিট** (Credit) tab, All services → **ক্রেডিট আর সঞ্চয়** (Credit and savings), and by voice. The loans and savings are from the same made-up bank, Kadam Bank, and the money is demo money.

- **Credit score** ("আমার ক্রেডিট স্কোর কত"): 300 to 900, worked out on the server from the account's own OmniPay history each time it is asked for, and it goes nowhere else. Each part is shown and said in plain words: how long the account has been used, money coming in, bills and payments, loans repaid, savings and the balance, with points taken away if the number has been reported. It also says the one or two things that would raise it the most. The score decides the loan: from 550 up to ৳5,000, from 620 ৳10,000, from 700 ৳15,000, and from 780 ৳25,000.
- **Loan** (লোন নিন, "৫০০০ টাকা লোন নেব ৩ মাসের জন্য"): for 1, 3 or 6 months at 9% a year. The read-back says the total and the monthly instalment before the yes and the identity check. Interest is charged for each month started, so repaying early costs less. One loan at a time; the Credit tab shows the next instalment and its date, and pays it or all of it ("লোনের কিস্তি দাও", "পুরো লোন শোধ করো"). An overdue instalment lowers the score, and a repaid loan raises it.
- **DPS** (ডিপিএস): the same deposit every month, ৳500 to ৳5,000, for 6, 12 or 24 months at 6–7.5% a year. The first deposit opens it; each later one is asked for and approved like a payment, never taken by itself.
- **FDR** (এফডিআর): one deposit of ৳5,000 or more for 3, 6 or 12 months at 6.5–8% a year.
- **Closing** a plan brings its money back to OmniPay. Profit is earned by the day. At the end the whole profit is paid; before the end, half of what has been earned so far, and the read-back says how much.

AI apps connected over MCP can't take loans or move savings.

## How money is protected

In the app, `security/DraftManager.kt` is the only code path that can ask for a payment, for voice and manual flows alike. In order, it requires:
1. a live draft (2-minute expiry) within the limits (৳25,000 per transaction, recharge ৳20–1,000, never above the balance, with cash out's charge on top; adding money needs the bank to have it instead, and a loan or closing savings brings money in, so the balance doesn't matter either; the server adds daily and monthly limits). For a bill or a purchase, the amount comes from the server; for a money request or a repeating payment, the receiver and amount are the request's or the schedule's and can't be changed. A group send is one draft of up to 7 payments, each with its own fraud check;
2. a fraud check that isn't "blocked" (and for "danger", two separate yeses);
3. an explicit yes. It is tapped, or detected in code by `agent/Affirmation.kt`, never judged by the model. Everyday wording counts ("okay", "go ahead", "ঠিক আছে, পাঠিয়ে দাও"), but only when every word is a known one, so "okay, but make it 600" is not a yes. It can't come from the same utterance that created the draft;
4. a passed identity check (face, fingerprint or PIN; not face alone from ৳5,000), after which the draft is checked again.

A payment an AI agent asks for goes through the same server checks, plus two of its own: the owner's yes in the app, and a face or fingerprint check made for that very request in the last 2 minutes. The PIN doesn't count, because it can be watched or talked out of someone.

The server doesn't take the app's word for any of it. In `backend/vigil/wallet.py` it needs its own fraud check of that exact payment, its own identity check made for that payment, and enough balance. Then it moves the money once, however often the request is repeated.

Read-backs and success messages are built from the draft, not from model text.

## Code map

| Path | What |
|---|---|
| `agent/` | Assistant client, 5-round orchestrator, tool declarations and `ToolExecutor`, system prompt, offline fallback, `Affirmation` (yes and no), `AgentRequests` (how an AI app's request is read out) |
| `ui/screens/requests/`, `ui/screens/bills/` | Request money (ask, answer, pay) and bill payment |
| `ui/screens/everyday/`, `agent/EverydayTools.kt` | All services, group send, repeating payments, limits, offers, statements (and their PDF), and their voice tools |
| `ui/screens/banking/`, `agent/BankingTools.kt` | Add money, transfer to bank, cash out and in, nearby agents (`util/Whereabouts.kt`: the phone's rough location, used only on the phone) and remittance, and their voice tools |
| `ui/screens/credit/`, `agent/CreditTools.kt` | The Credit tab (score and loan), taking a loan, savings (DPS and FDR), and their voice tools |
| `ui/screens/store/`, `agent/StoreTools.kt` | The store, purchases and their codes, donations, and their voice tools. Web-shop orders come in as QR codes or `omnipay://pay` links (`util/QrPayload.kt`, `MainActivity`) |
| `security/` | `DraftManager`, `Identity` (face, fingerprint and PIN), `Sim` (the account's SIM in this phone), `OwnerActions` (changes to the account), `FraudShield` (fraud checks) |
| `net/` | `Backend`: the server connection and this install's token. `Wallet`: balance, history and payments |
| `kyc/` | Reading the NID, the face scan, face matching |
| `voice/` | `SpeechRecognizer` and `TextToSpeech` wrappers |
| `data/` | Repositories, settings (DataStore), a copy of the server's last answer (Room), `PhoneBook` (the phone's contacts) |
| `navigation/`, `ui/` | Nav graph, screens, components, theme |
| `OmniPayApp.kt` | Manual DI (`AppContainer`) |
| `/backend` | Server: accounts and identity, balances and payments, Gemini access (Groq as backup), push notifications, fraud checks, the MCP server and its OAuth sign-in for AI apps. FastAPI, Postgres, scikit-learn |

- **Design:** Material 3 Expressive. The choices and the shared components are in [`docs/design.md`](docs/design.md).
- **Theme:** `ui/theme/Color.kt` is generated. To change it, replace `docs/material-theme.json` and run `python3 tools/generate_theme.py`. The colour vision schemes come from `tools/generate_color_vision.py`, and a test checks them with a simulation.
- **Copy:** strings sit next to their use as `tr("বাংলা", "English")`, so the language switches instantly and speech shares the same text.
- **Adding a feature:** anything a button can do needs a tool too. Declare it in `ToolDeclarations` and add a handler in `ToolExecutor`; a test fails if the two don't match. Account changes go through `security/OwnerActions.kt`, so touch and voice share one set of rules.
- **Live agent test:** `OMNIPAY_LIVE=1 ./gradlew testDebugUnitTest --tests '*LiveGemini*' -i` runs the voice commands above and one for each account and settings feature, as text, against the real server and Gemini. It is skipped otherwise.

## Releases

Versions follow [semantic versioning](https://semver.org): new features raise the middle number (0.6.1 → 0.7.0); fixes and small changes raise only the last one (0.6.0 → 0.6.1); 1.0.0 will be the first version for real users. [`CHANGELOG.md`](CHANGELOG.md) lists the changes.

1. Set `omnipay.version` in `gradle.properties`. It is the only place: the app's version name and code, the tag and the file name come from it.
2. Add a section for it to `CHANGELOG.md`. It becomes the release notes.
3. Check that this README, `docs/` and `backend/README.md` still match the app, including the limitations below.
4. Commit, push, then run `tools/release.sh`. It runs the tests, builds and signs the APK, checks it for secrets, tags the commit and publishes the release.

Signing needs `release.keystore` and `keystore.properties` in the project root (git-ignored; ask a teammate). **Keep a backup.** Without that keystore, nobody can install an update over an existing install.

## Known limitations and next steps

- The server knows which account a phone is logged in to, but not whether the caller is really our app, so its limits are what prevents misuse. **Next:** Play Integrity.
- A good video of the owner can fool the face check. See [`docs/identity.md`](docs/identity.md#weak-points). Larger payments therefore need the PIN or fingerprint.
- The SIM check runs on the phone, so someone who takes the app apart could skip it. A phone that can't send SMS and doesn't report its own number can't pass it. It has only been tried on an emulator, not yet with Bangladeshi operators. **Next:** test it on Grameenphone, Robi, Airtel, Banglalink and Teletalk SIMs; later, have the operator confirm the number.
- Speech and the face check still need proper testing on real phones, with real users. So do the colour vision schemes, which have only been checked with a simulation.
- The team's Gemini and Groq keys are on free plans: Gemini allows 15 requests a minute for all users together, and one command takes one to three. Over that, the larger Gemini models are tried, then Groq, then the app falls back to simple commands. Google and Groq may use free-plan requests to improve their products. **Next:** turn on billing before more than a few people use it at once.
- The server is on a free plan that sleeps after 15 minutes without traffic. An uptime monitor keeps the team's copy awake. If it does sleep, it takes about half a minute to start, and until then nobody can log in.
- Response time depends on Gemini's load (about 1–9 s in our tests). Overloaded models fall back to larger ones, then to Groq (under a second in our tests).
- No wake word like "Alexa". It would keep the mic on all the time, and Android has no Bangla one to build on. Holding volume-up does the same job.
- An AI app's request waits 5 minutes. With notifications turned off, you only see it while OmniPay is open.
- Push notifications need Google Play services, so phones without them (some Huawei phones, for example) only see requests with the app open.
- A connection gets every permission it asked for; they can't yet be narrowed in the app. Disconnecting is always possible.
- Account Health and Import Credit Data are "শীঘ্রই আসছে" screens.
- The credit score only looks at the account's own OmniPay history, with simple fixed weights, and the loans and savings are a sample bank's. A month is 30 days, and instalments are never taken by themselves, so a DPS only matures if each one is paid. **Next:** a scoring model checked against real repayment data, and a licensed lender.
- The money isn't real. Adding money, transfers to the bank and cash out only move it between the wallet and a sample bank or agent shop, and money sent to someone without OmniPay can only be collected by signing up. **Next:** a licensed payment partner, real banks and an agent network.
- The agent shops, their places and hours, and the remittance companies, rates and senders are samples. Whether a shop is open goes by its hours, not by whether it really is.
- The bill companies are samples with made-up bills, and the cashback offers are samples too. **Next:** real billers and offers through a payment partner.
- The store's sellers, tickets and codes are samples: a ticket can't be used on a real bus. Any website could show an OmniPay checkout link, but it only pays a sample seller's order that the server made, for that order's amount. **Next:** real merchants, with their own accounts and a merchant API.
- Repeating payments need the owner each time, on purpose: OmniPay never moves money without a yes and an identity check for that payment. The reminder is checked every 10 minutes, so it can come a little after midnight.
- The demo accounts all share one number, but each one's balance, limits, favourites and repeating payments are its own. Their payments don't go into the fraud records, and they can only report the sample numbers, so a demo can't change what real accounts see.
- Money waiting for someone without OmniPay goes back only when the sender's account is next read (any app open does it), not exactly at 7 days.
- Money waiting for a number goes to whoever signs up with that number first. Sign-up shows that the phone has the number's SIM, but there is no SMS code from the server, so someone who gets past the SIM check on the phone could collect it. **Next:** an SMS code sent by the server, or the operator confirming the number.
- NIDs aren't checked against the government database, and the card's photo isn't compared with the person. **Next:** an approved eKYC provider.
- Every account starts with the same sample balance and history. The hotline number is fake.

## License

[MIT](LICENSE) © 2026 Anindya Saha, Md. Muktadirul Haque Maruf, Twaha Rahman, Soumitra Saha and Tanvir Alam Shihab (team **JU_MergeConflict**).

The bundled fonts (Anek Bangla, Hind Siliguri, Plus Jakarta Sans) are not covered by MIT. They use the SIL Open Font License 1.1; see [`docs/font-licenses/`](docs/font-licenses/).

The face recognition model is MIT © 2019 syaringan357; see [`docs/model-licenses/`](docs/model-licenses/).

The fraud backend is adapted from [Vigil](https://github.com/A7reus/Vigil), MIT © 2026 Anindya Saha, Md. Muktadirul Haque Maruf and Twaha Rahman; see [`backend/LICENSE`](backend/LICENSE).
