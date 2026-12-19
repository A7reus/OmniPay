# Changelog

Versions follow [semantic versioning](https://semver.org).

## 0.14.1 (2026-12-19)

Fixes from a review of security, robustness and accessibility. The server half is live on its own; update the app as well.

### Security
- **A face alone can no longer change how the account is proved.** A new PIN, a new face, adding or removing the fingerprint, and deleting the account now need the PIN or this phone's fingerprint from the last 10 minutes. The face still logs in and pays under ৳5,000. If you forget the PIN and have no fingerprint, the team has to reset the account.
- Only the demo account can start over with the sample data. A real account keeps its loans, limits and history.
- One account's payments are made one at a time, so payments sent together can't each slip under the day's or month's limit.
- A payment to a person, rather than a shop, counts as sending money, with sending's limits. Over-limit amounts are refused before the read-back, and in a group send each person's amount is checked against the ৳25,000 for one payment.
- The largest loan can now be paid off in one go: a loan repayment may be more than ৳25,000.
- Paying all of a DPS's instalments on the first day no longer earns profit for months that haven't come yet.
- A "yes" only confirms a payment while that payment is what's being asked about, so a yes to the assistant's own question can't confirm an older one.
- "ঠিক করে দাও" ("fix it") and questions such as "is that right?" or "ঠিক আছে কি?" are no longer taken as a yes.
- An AI app can't choose the name OmniPay reads out for whoever it wants to pay. OmniPay says the name from your contacts, or the number and that it isn't in your contacts, and reads the app's note as the app's own words.
- A phone that logged out, or whose login ran out, gets no more push notifications.
- The assistant only answers a phone that is logged in, with a daily limit for each internet address too.
- Wrong PINs from other phones no longer lock the PIN on the owner's own phone.
- The demo account's payments stay out of the fraud records, and it can only report sample numbers.

### Fixed
- Locking the app while an answer is coming no longer speaks it on the lock screen.
- Dates and "today" use Bangladesh time, whatever the phone's time zone.
- On a phone with two SIMs, sign-up records the SIM that really has the number.
- A payment the server made but whose receipt didn't come back is now shown as done, instead of crashing or inviting a second payment. If the answer never comes, OmniPay says to check Activity before trying again.

### Accessibility and design
- TalkBack says each step's title when a payment moves on to the amount, the read-back or the receipt.
- The keypad no longer moves when an error appears: the error shows under the Next button.
- Choices such as the operator, the amount, the bill company, the Activity filter and how often a payment repeats are read as one choice out of several. So are the language and other button groups in Settings, which TalkBack didn't hear as choices before. Group send's people say whether they are chosen.
- At large text sizes, long Bangla titles, the tab names and the balance slider shrink to fit instead of being cut off. A choice of more than three options is stacked.
- Skipping or stopping a repeating payment, declining a request and adding a favourite show their result on screen as well as saying it.
- Declining a request, withdrawing your own and stopping a repeating payment ask first. Decline is no longer next to Pay.
- Cash in is read back before it is confirmed, as every other flow is.
- A bill is shown and confirmed once, not twice.
- Group send and Mobile recharge use OmniPay's own keypad for amounts.
- With reduced motion, the Limits bars don't move and Home's More tiles only fade.
- Activity's filters cover every kind of money: received, recharge and bills, payments and shopping, bank and cash, loans and savings, cashback, and charges.
- Transfer to bank, cash in, loans and the Activity tab have icons of their own.

## 0.14.0 (2026-12-19)

### New
- **Credit score.** The ক্রেডিট (Credit) tab is no longer "coming soon". It shows a score from 300 to 900, worked out from your own OmniPay history, with each part of it in plain words and what would raise it most ("আমার ক্রেডিট স্কোর কত?").
- **Loans** from the sample bank, কদম ব্যাংক (Kadam Bank), for 1, 3 or 6 months at 9% a year, up to what your score allows ("৫০০০ টাকা লোন নেব ৩ মাসের জন্য"). The read-back says the total and the monthly instalment before the yes and the identity check. Repaying early costs less, since interest is only for the months started. Repaying a loan raises the score; an overdue instalment lowers it.
- **Savings:** a DPS (the same deposit every month, each one asked for and approved) or an FDR (one deposit for a fixed time), with profit by the day. Closing one brings the money back, with half the profit earned so far if it's before the end ("মাসে ১০০০ টাকার ডিপিএস খুলব ১২ মাসের জন্য", "আমার সঞ্চয়").
- All services has a new group, ক্রেডিট আর সঞ্চয় (Credit and savings).

### Changed
- Activity and receipts show the loan or savings plan each entry belongs to.

## 0.13.0 (2026-12-18)

### New
- **Add money** from your own sample bank account or debit card at a made-up bank, কদম ব্যাংক (Kadam Bank), which starts with ৳1,00,000 (Home → More → অ্যাড মানি, or "কার্ড থেকে ৫০০০ টাকা অ্যাড মানি করো"). It's read back and confirmed with a yes and an identity check, like a payment.
- **Transfer to bank:** from OmniPay to that bank account ("ব্যাংকে ২০০০ টাকা পাঠাও").
- **Cash out** at ten sample agent shops, with a 1.5% charge that the read-back says, with the total, before the yes ("কাছের এজেন্ট থেকে ১০০০ টাকা ক্যাশ আউট করো"). Only an open shop can be used; two are open day and night.
- **Cash in:** a sample agent sends money to your OmniPay, from ৳50. In real life you'd hand them the cash.
- **Nearby agents:** each shop's area, distance, hours and whether it's open now, and the way there in your map app. Allow the phone's rough location ("allow location") to see the nearest first; it is only used on the phone.
- **Remittance:** once a day, a sample relative abroad sends money home through one of three sample companies, and the government's 2.5% incentive comes on top.

### Changed
- Activity shows the cash-out charge and the remittance incentive as their own entries, and the bank account or exchange rate on each.
- Add money, transfer to bank, cash out and cash in each have daily and monthly limits.
- Paying a bill, a store seller, a charity or an agent for the first time no longer warns "you have never sent money to this number": the server has already checked it is one of OmniPay's own.
- Earlier versions of the app leave the charges and incentives out of Activity: update to this one.

## 0.12.0 (2026-12-18)

### New
- **Store.** Bus, train and cinema tickets, game top-ups, gift vouchers, and internet and minute packs, from sample sellers (Home → More → স্টোর, or "চট্টগ্রামের বাসের টিকিট কাটো"). The server holds the order at its own price; paying it has the usual read-back, yes and identity check. OmniPay then says the ticket number, voucher code or reference one character at a time, and keeps it in **আমার কেনাকাটা** (My purchases) and in Activity.
- **Pay with OmniPay on websites.** The server has a sample web shop at `/shop`. Its checkout shows a QR code and a "Pay with OmniPay" link that opens the app. Either way, OmniPay pays exactly that order, for its own amount, once.
- **Donations.** Give to one of four sample charities, from ৳10 ("আশার আলো ফাউন্ডেশনে ১০০ টাকা দান করো"). The thank-you notification has the receipt number.
- **More bills:** school fees, municipal tax, insurance, microfinance instalments and cable TV, each with a sample company.

### Changed
- The ৳25 shop cashback also counts store purchases of ৳500 or more.
- Earlier versions of the app can't read histories with purchases or donations in them: update to this one.

## 0.11.0 (2026-12-18)

### New
- **Group send.** Send to 2–7 people at once, the same amount or one each ("করিম, ফাতেমা আর সুমিকে ১০০ টাকা করে পাঠাও"). It is read back once and needs one yes and one identity check; each person still gets their own fraud check. If one payment is refused, the others still go and OmniPay says who was missed.
- **Repeating payments.** Every month or every week, for rent, a parent's allowance or an instalment. They never pay by themselves: on the day OmniPay sends a notification, shows it on Home and offers to pay it, with the usual read-back, yes and identity check. A date can be skipped, and a repeating payment stopped. The demo account starts with its rent due today.
- **Favourites.** "Add to favourites" after a payment, or by voice. Favourites come first, with a star, when choosing whom to pay.
- **Daily and monthly limits** for sending, paying and recharging, in Bangladesh time, with a Limits screen and "লিমিট কত বাকি?". The server refuses a payment over a limit before asking for the yes.
- **Monthly statements** as a PDF, in the app's language, to save, print or send: Activity → স্টেটমেন্ট, or "গত মাসের স্টেটমেন্ট দাও".
- **Cashback offers** on bills, recharges and shop payments, credited by themselves right after a qualifying payment, with an Offers screen. The offers are samples.
- **All services:** one list of every feature, under Home → More.

### Changed
- Activity has a Cashback filter. Cashback and bills can't be reported as fraud, since there's no person to report.
- Starting the demo over also resets favourites, repeating payments and cashback.
- Earlier versions of the app can't read histories with cashback in them: update to this one.

### Fixed
- Updating the app no longer leaves a blank screen. The copy of the account kept on the phone now survives updates, and if it is ever missing, the app asks the server, or for the number to log in again, instead of waiting forever.

## 0.10.0 (2026-12-18)

### New
- **Send money to any number.** If the number has no OmniPay account, OmniPay says so before you confirm: the money waits 7 days for them to sign up with that number, reaches them the moment they do, and otherwise comes back to you. "Tell them by SMS", or saying "ওনাকে জানাও", opens your messages app with an invitation. Activity shows what is waiting and what came back.
- **Request money.** Ask an OmniPay account for money from Home or by voice ("করিমের কাছে ২০০ টাকা চাও"). They see it on Home, hear it read out and get a notification, and can pay it, for exactly that amount, through the usual read-back and identity check, or decline it. "কে কে টাকা চেয়েছে?" reads out who is asking, and "yes" pays the first one. Requests last 7 days and can be cancelled.
- **Bill payment.** Electricity, gas, water and internet bills with four made-up sample companies. OmniPay finds last month's bill from the meter or customer number, reads it back and pays it once, and remembers the number for next time ("বিদ্যুৎ বিল দাও").

### Changed
- Home: Request money and Bill payment are on the first rows; Account health and Import credit data moved under More.
- The money notification channel is now "Money and requests".
- AI apps can still only send money to OmniPay accounts.

## 0.9.0 (2026-12-18)

### New
- **OmniPay needs the SIM of your account's number.** Without any SIM in the phone, nothing opens, not even sign-up. At sign-up and login the phone shows that it has the SIM for the number given: from what Android says the SIM's number is, or, when it doesn't say, by one silent data message from the phone to that number that has to come back. It doesn't show up in the Messages app; the operator may charge for one SMS. Taking the SIM out, or swapping it, locks the app until it is back, and stops notifications for the account. Accounts from before this version prove their SIM once when they first open it.

### Changed
- The consent text at sign-up says the number's SIM has to be in the phone, and that the check may cost one SMS.
- The assistant knows about the SIM rule and won't suggest a way around it.

## 0.8.0 (2026-12-18)

### New
- **Push notifications.** OmniPay tells you when an AI app is waiting for your approval or someone sends you money, even while it is closed. Tap the notification to open OmniPay and answer there; nothing can be approved from a notification. OmniPay asks once after you log in (Android 13 and later), and you can turn them on later in Settings, on the AI agent page, or by saying "allow notifications". The APK still holds no Firebase settings: it gets them from the server.
- **Groq as a backup for the assistant.** When Gemini is overloaded, out of quota or unreachable, the server asks Groq instead, so the assistant keeps understanding full sentences.

### Changed
- The privacy text at sign-up says conversations may go to Groq's AI when Google's is busy, and that notifications come through Google's Firebase.
- Connecting an AI app with notifications off ends with how to turn them on.

## 0.7.0 (2026-12-18)

### New
- **AI agents over MCP.** Claude and other AI apps can connect to OmniPay, check your balance and history, and ask to send money or recharge. Each connection and each payment needs your yes in the app and then your face or fingerprint, never the PIN; from ৳5,000 only the fingerprint. Requests pop up in the assistant and are read aloud, and "okay" or "no" answers them. The AI agent page shows the address, what is waiting and what is connected, and disconnects. See `docs/agents.md`.
- **Your phone's contacts.** The sample contacts are gone for real accounts. Allow the contacts and OmniPay shows who has an OmniPay account; only the numbers are checked on the server, and they aren't kept.
- **The voice assistant can be turned off.** Sign-up asks whether you want it. With it off the app stays quiet and the mic button becomes "Ask", for typing. Turning it off by voice asks first. Turn it on again in Settings, by asking, or by holding volume-up.

### Changed
- **Money can only be sent to OmniPay accounts.** Other numbers are refused before the draft, with an offer to recharge them instead.
- The old simulated GrokBot and OpenAI Dots connections are gone.

## 0.6.1 (2026-12-18)

### Changed
- **Only the balance on Home is hidden.** Slide the handle across the card to see it, or tap it. Notifications and payments always show their amounts.
- **Yes and no in your own words.** "Okay", "go ahead", "sounds good", "ঠিক আছে, পাঠিয়ে দাও" and the like now count, still decided by the app, not the AI. Anything that adds something, such as "okay, but make it 600", is still not a yes.
- Sign-up understands a few more ways to say "next", "go back" and "say that again".
- **A smaller mic button,** Material's standard 56 dp size, and a smaller mic in the assistant.

## 0.6.0 (2026-12-17)

### New
- **The assistant can do everything the buttons do.** New by voice: change your name, turn the face or fingerprint on or off, scan your face again, change the PIN, delete the account, reset the demo data, medium contrast, show or hide amounts, pick a QR picture from the gallery, call support, and open the phone's permission, voice and fingerprint settings.
- **The volume-up key also helps where the mic can't be used.** It tries your face or fingerprint again when OmniPay checks who you are, and gives you another gesture during the face scan.
- **Sign-up by voice:** say "name", "NID number" or "date of birth" to correct a detail that was read wrong.
- **In accessibility mode** the camera permission is asked for by itself, and after scanning a QR code you can simply say the amount.
- More commands work while the AI can't be reached.

### Changed
- **Activity always shows its amounts.** The eye icon there is gone.
- The titles of Activity and Settings no longer have an empty row above them.

## 0.5.0 (2026-12-17)

### New
- **Your balance, history and notifications are on the server,** the same on every phone. Money you send to another OmniPay user arrives in their account.
- **Amounts are hidden** until you tap the balance or the eye. The assistant still answers in full when you ask.
- **Colour vision:** separate colours for red-weak, green-weak and blue-weak sight, and for people who see no colours. Offered during sign-up and in Settings, by touch or voice.
- **Reduced motion** in Settings and sign-up.
- **Your account** has its own screen. Tap your name on Home to open it.

### Changed
- **Everything you press now springs,** even with a quick tap.
- **Payments of ৳5,000 or more need your PIN or fingerprint.** A face alone isn't enough.
- **The app locks after two minutes in the background.**
- The server checks every payment itself: the fraud check, who you are, and the balance. Without it, no payment is made.
- The mic icon is slimmer, and the notification badge no longer covers the bell.

### Good to know
- **Everyone should update.** Older versions still keep their own balance on the phone, which no longer matches the server.
- Balances start again from the sample amount, ৳12,450.75.

## 0.4.0 (2026-12-17)

### New
- **Hold volume-up to talk,** anywhere in the app. A short press still changes the volume.
- **The first screen speaks first.** It greets you, explains the volume button and turns on the mic. Say "ভয়েস গাইড" or "voice guide" for accessibility mode.
- **In accessibility mode the mic opens by itself** once you're recognised. Opening the app and giving a command needs no touch.
- During the NID scan you can say "মুখে বলব" or "say it instead".

### Changed
- **New design in Material 3 Expressive** on every screen: larger type for what matters, grouped lists, buttons that change shape when pressed, springy movement, and stronger use of colour.
- The mic is in the same corner on almost every screen.
- Accessibility mode turns on by itself for people who use TalkBack.

## 0.3.0 (2026-12-17)

### New
- **Your account is on the server.** Log in on any phone with your mobile number and your face or PIN.
- **OmniPay PIN:** five digits, for when nothing else works.
- **Fingerprint** can be added during sign-up.
- The **date of birth** is chosen from a calendar, or said.
- Settings: change your PIN, turn your face or fingerprint on and off, and delete your account.

### Changed
- **The app opens by looking for your face,** and falls back to the OmniPay PIN. It no longer uses the phone's own fingerprint, PIN or screen lock by itself.
- Payments use the same check: face, then PIN, with the fingerprint one tap away.

### Fixed
- The fingerprint prompt could appear instead of the face check: after allowing the camera "only this time", in poor light, or while the camera was still starting.

### Good to know
- **Accounts made in 0.2.0 have to sign up again.**
- The app now needs internet to open.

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

The first version: Bangla-first voice banking with an AI agent, send money, recharge, QR payments and connected agents. Shared inside the team only.
