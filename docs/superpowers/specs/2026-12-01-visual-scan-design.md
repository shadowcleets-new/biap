# Visual scan: recognise a packed design by sight

Status: approved in conversation on 2026-12-01. Awaiting the owner's review of this document.

## Goal

Point the phone at a packed garment (in plastic, creased, with glare, in shop lighting) and
open the exact design from the catalogue. The garments carry no QR codes or barcodes.

**The promise:** the scanner never opens a wrong design on its own. It opens a design only
when one design clearly wins. When the result is close, it asks. When nothing matches, it
says so. Every answer a person gives teaches it.

## Scope

- Android only. The app has no iOS version, and an iOS version would be a separate project.
- Every supported phone: minSdk 24 (Android 7, 2016) and newer, budget to flagship, fully
  offline.
- A Pixel 9 (and any phone that offers one) uses its GPU or NPU delegate. Every other phone
  falls back to CPU automatically.

## How recognition works

1. **Fingerprints.** A fixed on-device image-embedding model, MediaPipe Image Embedder with
   MobileNet-V3 (about 5 MB, shipped in the app), turns an image into a vector. A colour
   signature (a hue/saturation histogram of the central garment area) is stored beside it.
   Together they make one *fingerprint*, about 1 KB once quantised.
2. **Catalogue fingerprints.** Every catalogue photo gets one fingerprint. They are computed
   on the phone when a photo is added or changed, in the background, and stored locally in
   Room. Nothing is retrained.
3. **Learned fingerprints.** Each confirmed scan adds the scanned frame's fingerprint to that
   design. A confirmed scan is one of:
   - a tap on the "Which one is it?" sheet;
   - a tap in "It's one of these…";
   - an automatic open that the person did not back out of within 5 seconds.
4. **Matching.** The live frame's fingerprint is compared with every fingerprint by cosine
   similarity. A design's score is its best fingerprint's score, adjusted by the colour
   agreement. With about 45 designs × (5 photos + learned scans), this takes milliseconds.
5. **Stability.** The camera analyses about 3 frames a second. A decision needs the same
   top design in 3 consecutive frames, so a single frame spoiled by glare cannot decide.

## Decisions

Let *top* be the best design score and *gap* = top − runner-up.

| Condition | Result |
|---|---|
| top ≥ OPEN and gap ≥ MARGIN, colour agrees, stable for 3 frames | Short vibration, then the design page opens with the size from the tag pre-selected |
| top ≥ ASK but the open test fails | Sheet: "Which one is it?" with up to 3 designs, each with its photo, plus "None of these" |
| top < ASK | "Not in your catalogue": **Add as new design** (scanned photo pre-attached) and **It's one of these…** (nearest 5) |

The thresholds OPEN, ASK and MARGIN are set by the evaluation below. They are chosen so that
**wrong automatic opens = 0** on every test set, at the cost of asking more often if needed.

## Size from the tag

ML Kit on-device text recognition (bundled Latin model, offline) reads the frame. The first
token that equals a house size wins. `XXL` normalises to `2XL`, matching the app-wide rename.
If nothing is read clearly, the design opens with no size selected.

## Company-wide learning

- Learned fingerprints sync through the existing company sync, one Firestore document each,
  in a new `scanPrints` collection. Each document holds the design id, the vector, the colour
  signature, who confirmed it, when, and the model version.
- Sync is incremental and live, the same as designs: about 1 KB per confirmed scan, sent
  once. Opening the app transfers nothing extra. Everything runs off the main thread.
  Offline confirmations upload when the phone reconnects.
- Rules:
  - Any active member may create a fingerprint for an existing design.
  - Only an Owner or Admin may delete one.
  - Documents are write-once (no edits).
  - Rule tests are added to `firestore-tests/`.
- Review: an Owner or Admin can see a design's learned scans (thumbnail, who, when) and
  remove a bad one. The removal reaches every phone.
- Model upgrades: a new model ships in an app update with a new model version. Catalogue
  fingerprints are rebuilt on the phone from the photos. Learned fingerprints from older
  versions are ignored until rebuilt from their stored thumbnail (a 96 px JPEG kept in
  Storage).

## Screen

- Full-screen CameraX preview with a frame guide and the hint "Point at the pack".
- Controls: torch, "Pick a photo" (gallery or WhatsApp image), close.
- Results open as described in the Decisions table.
- A note appears when designs have no photo: "N designs have no photo and can't be scanned
  yet" (tap to list them).
- If a QR code is in view, it is used directly, so existing printed labels keep working.
- Needs the CAMERA permission (new). It is asked for on the first scan with a one-line
  reason. If it is refused, "Pick a photo" still works.
- Role gating is unchanged. The scan opens the design page, which already hides what the
  role may not see.

## Entry points

The scan button on the main screen and the home-screen widget's "Scan label" both open this
screen. Google's code scanner and its dependency are removed once QR reading is handled
in-app. ZXing stays because it still draws labels.

## Evaluation (before release)

1. **Practice exam from the owner's photos:**
   - Use the catalogue photos from the 2026-12-01 phone backup. They stay on this computer
     and are never uploaded or committed.
   - Leave-one-out: each photo of a design with two or more photos is queried against the
     rest.
   - Hard copies: glare, blur, tilt, dim/yellow light, partial frame and crease-like warp.
2. **Scorecard per test set:**
   - wrong automatic opens (must be 0);
   - correct automatic opens;
   - sent to choices (the correct design must be among them).
3. **Real scans:** the owner photographs about 15 packs as they would scan them, including
   hard cases. Release only if wrong automatic opens are still 0.
4. **Automated tests:** unit tests for scoring and decisions, size parsing, fingerprint
   encoding and sync merge. Rule tests for `scanPrints`.
5. **Device checks:** emulator walkthrough, then the owner's phone.

## Build order

1. Fingerprinting, matching and the practice exam with its scorecard.
2. Scan screen and decisions.
3. Size from the tag.
4. Learning, company sync, rules and Owner/Admin review.
5. Swap the entry points; remove the Google code scanner.

## Out of scope

- An iOS app.
- Cloud or Gemini recognition (possible later as an optional second opinion).
- Retraining a custom model.
