# Face login

Everything runs on the phone. No picture is saved or sent.

1. **Sign-up** (`kyc/FaceGuide.kt`): look straight, do two random gestures (turn left or right, smile, blink), look straight again. Any gesture can be swapped and there is no time limit. The straight-ahead frames are averaged into 192 numbers.
2. **Storage** (`security/FaceVault.kt`): those numbers, encrypted with a key held by the Android Keystore. Settings → *মুখ দেখে লগ ইন* turns it off and deletes them.
3. **App launch** (`kyc/FaceCheck.kt`): three matching frames of one face, plus a blink or an 18° head turn. If nobody is seen for 4 seconds, or there is no match within 12, the fingerprint and PIN prompt appears. After 5 refusals, face login stays off until the owner uses that prompt.

Face login only opens the app. **Payments always need the phone's own fingerprint, face or PIN**, because a front camera can be fooled by a good video.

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
