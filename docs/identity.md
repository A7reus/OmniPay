# Signing in: face, fingerprint and PIN

The server decides who gets in, not the phone's own lock. The same check opens the app, logs in on a new phone, and approves payments.

| | What the phone does | What the server keeps |
|---|---|---|
| **Face** | Checks for a live person, then turns the face into 192 numbers. No picture is saved or sent. | Those numbers, encrypted with `IDENTITY_KEY` |
| **PIN** (5 digits) | Takes it on OmniPay's own keypad, never by voice | A slow hash mixed with `IDENTITY_KEY` |
| **Fingerprint** | Android never gives an app the fingerprint. The phone's secure chip makes a key that only the owner's finger unlocks, and signs a one-time challenge with it. | The public half of that key, for this phone only |

`IDENTITY_KEY` is an environment variable, not in the database, so a copy of the database alone isn't enough to read faces or guess PINs. **If it is lost or changed, everyone has to sign up again.**

## The order

1. **Face, by itself.** Five looks at one face, plus a blink or an 18° head turn. At least three looks must match. If the camera isn't allowed, Android's question comes up.
2. **PIN,** after 3 refused tries, 8 seconds without a face, or 30 seconds in all. The keypad also has *Use your face* to try again.
3. **Fingerprint,** if it was set up, is one tap away at any time. People can choose in their account to be asked for it first.

**From ৳5,000, a payment needs the PIN or fingerprint.** The server refuses a face for it, whatever the app sends. The amount is `strong_taka` in `backend/thresholds.yaml`.

Each proof for a payment counts for that payment only. A login lasts 24 hours on the server, and the app locks after two minutes in the background.

Limits: 5 wrong PINs lock the PIN for 15 minutes. After 10 refused faces in a row, the face stays off until the PIN or fingerprint is used. The numbers are in `backend/thresholds.yaml`.

## Where it is

- `security/Identity.kt`, `Fingerprint.kt`, `Verifier.kt`, `ui/screens/auth/VerifyScreen.kt`, `kyc/FaceCheck.kt`
- `backend/vigil/people.py`
- Sign-up face scan: `kyc/FaceGuide.kt`. Look straight, do two random gestures, look straight again. Any gesture can be swapped and there is no time limit.

## Weak points

- **A good video of the owner can fool the face check.** It stops photos, not screens. That is why larger payments need the PIN or fingerprint.
- The check for a live person runs on the phone. Someone who takes the app apart could send saved numbers instead, so those numbers must stay secret.
- There is no SMS code at sign-up, so nobody proves that the mobile number is theirs.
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
