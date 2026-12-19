# Signing in: face, fingerprint and PIN

The server decides who gets in, not the phone's own lock. The same check opens the app, logs in on a new phone, and approves payments.

| | What the phone does | What the server keeps |
|---|---|---|
| **Face** | Checks for a live person, then turns the face into 192 numbers. No picture is saved or sent. | Those numbers, encrypted with `IDENTITY_KEY` |
| **PIN** (5 digits) | Takes it on OmniPay's own keypad, never by voice | A slow hash mixed with `IDENTITY_KEY` |
| **Fingerprint** | Android never gives an app the fingerprint. The phone's secure chip makes a key that only the owner's finger unlocks, and signs a one-time challenge with it. | The public half of that key, for this phone only |

`IDENTITY_KEY` is an environment variable, not in the database, so a copy of the database alone isn't enough to read faces or guess PINs. **If it is lost or changed, everyone has to sign up again.**

## The SIM

**OmniPay only works on a phone with the SIM of the account's number in it.** Before anything else happens with a number, at sign-up or login, the phone shows that it has that SIM:

1. **Android says so.** If one of the phone's SIMs reports that number, that is enough. It needs the phone permission, which Android calls "make and manage phone calls"; OmniPay makes no calls. Many SIMs don't report their number.
2. **Otherwise, a message comes back.** The phone sends a data message from the SIM of that number's operator to the number itself. It only arrives back if that SIM is in the phone. It carries 16 random bytes that are made for this check alone and never shown or stored, and it only counts if it comes from that number. A data message goes to OmniPay, not the Messages app, so there is nothing in anyone's inbox to read or forward, and Android doesn't hold it back the way it holds back ordinary texts that carry codes. It needs the SMS permission, and the operator may charge for one SMS.

Android gives every SIM an id that stays the same while it is in the phone. The app keeps the id of the SIM it proved. While OmniPay is open it looks every two seconds:

- **No working SIM at all:** nothing opens, not even sign-up.
- **The account's SIM is gone,** or another one is in its place: the app locks and says so. Putting the SIM back opens it again, after the usual face, fingerprint or PIN. *Log in to another account* is the only other way out.
- Push notifications aren't shown either.

Accounts from before 0.9.0 prove their SIM once, the first time they open the new version. Debug builds have *DEBUG: trust this SIM* for emulators, whose SIM can't have a Bangladeshi number. The demo account has no number, so it isn't checked.

Code: `security/Sim.kt` (`SimProof`, `AndroidSimCards`), `ui/screens/auth/SimScreens.kt`.

## The order

1. **Face, by itself.** Five looks at one face, plus a blink or an 18° head turn. At least three looks must match. If the camera isn't allowed, Android's question comes up.
2. **PIN,** after 3 refused tries, 8 seconds without a face, or 30 seconds in all. The keypad also has *Use your face* to try again.
3. **Fingerprint,** if it was set up, is one tap away at any time. People can choose in their account to be asked for it first.

**From ৳5,000, a payment needs the PIN or fingerprint.** The server refuses a face for it, whatever the app sends. The amount is `strong_taka` in `backend/thresholds.yaml`.

Each proof for a payment counts for that payment only. A group send (up to 7 people) is proved once for all of its payments, named one by one, and a face alone isn't enough when they add up to ৳5,000. A login lasts 24 hours on the server, and the app locks after two minutes in the background.

**Changing how the account is proved needs more than a face.** A new PIN, a new face, adding or removing the fingerprint, and deleting the account all need the PIN or this phone's fingerprint from the last 10 minutes. A face login is enough to use the account and pay under ৳5,000, but not to lock the owner out of it. Someone who forgot the PIN and has no fingerprint needs the team to reset the account.

Limits: 5 wrong PINs lock the PIN for 15 minutes. Wrong PINs on the owner's own logged-in phone are counted apart from those on other phones, so a stranger who knows the number can't lock the owner out. After 10 refused faces in a row, the face stays off until the PIN or fingerprint is used. The numbers are in `backend/thresholds.yaml`.

## Where it is

- `security/Identity.kt`, `Fingerprint.kt`, `Verifier.kt`, `ui/screens/auth/VerifyScreen.kt`, `kyc/FaceCheck.kt`
- `backend/vigil/people.py`
- Sign-up face scan: `kyc/FaceGuide.kt`. Look straight, do two random gestures, look straight again. Any gesture can be swapped and there is no time limit.

## Weak points

- **A good video of the owner can fool the face check.** It stops photos, not screens. That is why larger payments need the PIN or fingerprint.
- The check for a live person runs on the phone. Someone who takes the app apart could send saved numbers instead, so those numbers must stay secret.
- **The SIM check runs on the phone.** The server takes the app's word for it, so someone who takes the app apart could skip it. It still means a stolen PIN or a video of a face isn't enough on another phone. **Next:** have the operator confirm the number, which costs money per check.
- A phone without SMS (a data-only SIM, or no credit) can't send the check message, so it only works if Android reports the SIM's number.
- Nobody can get in without internet.

## How well it works

The model is MobileFaceNet (`assets/mobile_face_net.tflite`, 5 MB), from [this project](https://github.com/syaringan357/Android-MobileFaceNet-MTCNN-FaceAntiSpoofing) ([MIT](model-licenses/MobileFaceNet-MIT.txt)). It was measured on an emulator through the app's own code, with 2,320 photos from Labeled Faces in the Wild:

| Similarity needed | Same person accepted (one frame) | Strangers accepted (one frame) |
|---|---|---|
| 0.50 | 96% | 1 in 3,600 |
| 0.55 | 95% | 1 in 17,000 |
| **0.60 (used)** | **91%** | **1 in 158,000** |
| 0.65 | 85% | 1 in 900,000 |

The same-person figures come from 900 pairs, the stranger figures from 2.7 million.

Tried on an emulator camera: the owner gets in; a stranger, a still photo of the owner, the same photo tilted by up to 50°, and an empty room do not.

**Not known yet:**
- Accuracy for Bangladeshi faces, in poor light, or between relatives. Those photos are mostly of Western public figures. Test with real users before relying on it.
- How it behaves on real phones. It has only been run with a rendered 3D head.

## What the NID step does not do

It reads the card and checks the format, the age (18+) and, for 17-digit numbers, the birth year. It can't tell whether a card is real, and it doesn't compare the card's photo with the person. A real launch needs an approved eKYC provider with access to the Election Commission's database.
