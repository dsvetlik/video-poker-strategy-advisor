# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

An Android app that reads a video poker hand from a photo and recommends which cards to hold
for maximum expected value. The user photographs their video poker screen; the app identifies
the five dealt cards and applies Wizard of Odds optimal strategy.

## Project Status

- **Strategy engine: complete.** Plays by exact expected value, enumerating all 32 holds
  against every possible draw (~63 ms). Replaced the Wizard of Odds *simple* strategy lookup
  tables (99.46%), which were also hard-coded for 9/6 and so could not follow the pay table
  the app detects.
- **Card recognition: rewritten (Oct 2026) to use the Claude vision API.** This replaced the
  template-matching + Tesseract OCR stack, which never exceeded ~30-40% accuracy.
- **UI: complete, restyled Oct 2026.** Camera capture, gallery import, results with the hold
  shown on the cards, per-card correction in a bottom sheet. Material 3 on XML Views with a
  fixed dark palette (`values/colors.xml`, `values/themes.xml`).

## Architecture

```
📷 CameraFragment (CameraX capture or gallery pick, runs on cameraExecutor)
      ↓
🔍 CardRecognitionService → ClaudeVisionRecognizer
      full frame → Claude API → 5 cards + pay table
      ↓
📋 ResultsFragment → StrategyEngine → hold/discard recommendation
      ↓
🔧 CardPickerSheet (bottom sheet: fix any card; also the manual-entry path when offline)
```

No image preprocessing, cropping, or region detection happens anywhere. The whole frame
goes to the model.

### Why the vision API

The old approach fought a losing battle: document-trained OCR (Tesseract, ML Kit) can't read
digital video poker fonts, and OpenCV normalized cross-correlation on card images
overgeneralized badly — different cards matched the same template at 80%+ confidence, and
normalizing template sizes made it worse by destroying the distinguishing features. A vision
model reads any machine's screen with no templates and no per-machine training.

Recognition sends the **full frame**, not the crops — the model benefits from the surrounding
context (which cards are the dealt hand vs. the pay table), and it reads the pay table too.

### Key classes

| Class | Role |
|---|---|
| `recognition/ClaudeVisionRecognizer` | The API call. Downscale → base64 → Messages API with a JSON schema → parse to `Card`s plus the pay table rows. `parseResponse()` is pure and unit tested. |
| `recognition/CardRecognitionService` | Thin orchestrator. Maps model certainty to confidence, exposes the pay table rows and game name. |
| `strategy/StrategyEngine` | `getOptimalStrategy(cards)`. |
| `strategy/ExpectedValueCalculator` | Exact EV by enumerating every draw. Decides the hold and supplies the displayed figures. |
| `strategy/HandScorer` | Allocation-free scorer used only by the EV enumeration loop. |
| `strategy/PayoutTable` | Presets per game. Four of a kind has five payouts (5s-kings, 2s-4s, aces, and the last two with a kicker). `getExpectedReturn()` holds exactly computed optimal-play returns; null for any other table. |
| `strategy/PayTableReader` | Builds the `PayoutTable` from the rows read off the machine: a preset when the payouts match one, otherwise the table as read. Reports unsupported (a row with no category), incomplete, or missing. |
| `strategy/GameVariant` | `Game` enum and `GameVariant.fromLabel()`: which supported game a name is. Only a fallback for when the pay table could not be read. |
| `ui/correction/CardPickerSheet` | Rank grid + suit row for setting a card. |

The recognition layer only has to produce `List<Card>`; everything downstream is decoupled
behind that.

### Why OpenCV was removed (Oct 2026)

Earlier versions of this file claimed OpenCV card detection was "100% accurate". **That was
wrong.** Measured against the 33 real captures in `latest_device_debug/` and
`latest_debug_cards/`, **13 of 33 (~39%)** crop sets were bad: the detector returned the pay
table strip as "card 0" (aspect ratio 3.7), picked up 99x145 fragments of banner ads, and
missed the fifth card entirely.

This very likely contributed to the old template-matching failure — it was being fed the pay
table and advertisements as if they were cards, which would produce exactly the
"different cards matching the same template" behaviour that was blamed on the matching
algorithm.

Once recognition moved to the full frame, the crops had no job left except thumbnails on the
correction screen, which were wrong 39% of the time. Removing OpenCV took the APK from
**64.3 MB to 7.4 MB**.

### Photos must be upright before they are sent

The camera sensor always writes a landscape frame and records how the phone was held in
EXIF rather than rotating the pixels, and `BitmapFactory.decode*` ignores that tag. Held in
portrait, the screen therefore arrives lying on its side.

That is not a cosmetic problem. Measured on a real capture (ground truth J-S 6-H 3-S 9-H J-D):

| Input | Result |
|---|---|
| sideways, as the app used to send it | `J-D 9-H 3-S 6-H J-S` - exactly reversed, 3/3 runs |
| rotated upright | correct, 3/3 runs |

Every wrong answer came back `certain: true`, so nothing was flagged for review and the user
would have seen confident, wrong hold advice.

Two fixes, both needed:
- `CameraFragment.captureImage()` sets `imageCapture.targetRotation` at capture time, from
  an `OrientationEventListener` (the accelerometer). Without it the rotation freezes at
  whatever it was when the camera was bound. The display rotation is **not** a substitute:
  with auto-rotate off it is always portrait, so a landscape photo was tagged portrait and
  `UprightBitmap` then turned it onto its side. Symptom: 6s and 9s swapped.
- `utils/UprightBitmap` applies the EXIF rotation when decoding, on both the camera and
  gallery paths. Never call `BitmapFactory.decode*` directly for photos going to recognition.

Landscape is still preferable - the screen fills more of the frame, so each card gets about
twice the pixels - but orientation no longer decides correctness.

### Recognition accuracy is measured, not eyeballed

`tools/recognition_eval.py` sends every capture in `eval_captures/` (gitignored, local) to
the API several times and scores the replies against `tools/eval_labels.json`. Its `app`
variant must stay identical to the prompt, schema and model in `ClaudeVisionRecognizer`.
Measured Oct 2026 on 23 captures (11 distinct hands, six machines, mostly laptop screens):

| | Hands wrong | Machine wrong, bonus games |
|---|---|---|
| Haiku, old prompt (game name + "9/6" label), 5 runs | 17/115 | 52/60 |
| Haiku, pay table read row by row, 3 runs | 10/69 | 22/36 |
| Sonnet 5.5, pay table read row by row, 3 runs | 0/69 | 3/36 |
| **Haiku 5.5, pay table read row by row** (shipped), 3 runs | 0/69 | 0/36 |

"Haiku" without a version below means Haiku 4.5.

Every card error was a spade read as a club at `certain: true`; no rank was ever wrong.
Prompt wording did not fix that on Haiku (describing the two shapes: no change; asking for
the symbol's shape before the suit: worse), so the model was changed instead - first to
Sonnet 5.5, then to Haiku 5.5 the day it came out (7 Oct 2026), which did better still. Haiku also
misreads small pay table numbers (160 as 150, a flush of 7 as 5). Plain Jacks or Better was
right in every run with either model.

Sonnet's three misses were one row dropped from a Double Double Bonus table, which
`PayTableReader` now reports as incomplete rather than guessing. Haiku 5.5 read that row
every time. The set is small and has
few real casino screens - add captures and labels as they come in, and rerun before
changing the prompt or `MODEL`.

### Confidence model

The vision model returns `certain: true/false` per card, mapped to 1.0 / 0.5. Anything below
0.7 (`CardDisplayView.REVIEW_THRESHOLD`) keeps a warning icon on the card and turns the hint
line under the hand into "Not sure about card N". A card the user corrects goes to 1.0.

### Results screen

The recommendation shows as soon as the screen opens - there is no confirm step. The advice
is on the cards themselves: held cards get a HOLD label and gold outline, discards are
dimmed. Below that, the hold with its EV, then the next three holds with how much each gives
up. With fewer than five cards (recognition failed) or a duplicate card, it asks for the fix
instead of advising.

Tapping a card opens `CardPickerSheet`; the hold is recalculated when it closes. When a card
was empty, the sheet reopens on the next empty card, so entering a hand by hand is three
taps per card.

The top of the screen shows the game, the pay table and its return. **The pay table read
off the machine decides the game**, not the name on screen: the model once took "Jacks or
Better" from the last row of a Double Bonus table, and machines abbreviate ("10/7 DBL
BONUS"). In order:

1. A table the user picked with "Change game" always wins.
2. A table read in full is played as read - a preset if the payouts match one, otherwise
   "not a standard table" with exact advice and no return figure.
3. A table with a row the engine has no category for (four jacks-kings, wild card hands)
   means the game is unsupported: the screen says so and **shows no hold advice**.
4. A table that was incomplete or not read falls back to the game's name and that game's
   usual table, labelled as assumed. No name either means Jacks or Better with a warning,
   which is also the manual-entry case.

### Supported games

Jacks or Better, Bonus Poker, Bonus Poker Deluxe, Double Bonus, Double Double Bonus and
Triple Double Bonus. They are one engine: the games differ only in payouts, chiefly four of
a kind by rank and kicker, so `HandScorer` reports five four-of-a-kind categories and exact
EV does the rest. There is no per-game strategy code.

Wild card games (Deuces Wild, Joker Poker) are **not** supported: they need a different
scorer, and Joker Poker a 53-card deck. `GameVariant.fromLabel()` also rejects look-alikes
with their own pay tables (Super Double Bonus, Double Bonus Plus, Aces and Faces, Ultimate
X) rather than matching them to the nearest supported game.

Payouts shown as money are converted to coins by dividing by the jacks-or-better row. The
royal flush is always taken as 800 a coin (max bet), whichever column was read.

Suit symbols in text on the dark background go through `String.withTextSuits()`
(`ui/SuitText.kt`). Without it Android draws them as emoji, and the black club and spade
emoji are invisible on the dark theme.

### Camera screen

While a photo is being read the camera is covered by the frozen frame and a spinner. If the
read fails the frame stays, with the reason and three choices: try again (same photo, no
retake), enter cards manually, or take another photo. There are no progress toasts.

## Setup: API key (required)

Recognition needs an Anthropic API key in `local.properties` (gitignored):

```properties
ANTHROPIC_API_KEY=sk-ant-...
```

It reaches the app as `BuildConfig.ANTHROPIC_API_KEY`. **The key is recoverable from the
APK** — fine for personal use, but do not distribute builds. Without it the app fails fast
with "API key not configured" and falls back to manual card entry.

Model is `claude-haiku-5-5` (`MODEL` in `ClaudeVisionRecognizer`), about 3,500 input and
750 output tokens per scan - under a tenth of a cent at launch pricing ($0.10 / $0.50 per
million tokens), against about a cent for Sonnet 5.5. It was chosen by measurement; see "Recognition accuracy is measured" above before changing it.

## Development Commands

Java 17 is in `~/.zshrc`, but bash tool sessions need the explicit export:

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17 && ./gradlew build        # build
export JAVA_HOME=/opt/homebrew/opt/openjdk@17 && ./gradlew test         # unit tests
export JAVA_HOME=/opt/homebrew/opt/openjdk@17 && ./gradlew assembleDebug
export JAVA_HOME=/opt/homebrew/opt/openjdk@17 && ./gradlew clean
```

**Deployment: install directly.** The phone is paired over wireless debugging, so after a
build just run:

```bash
~/Library/Android/sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
~/Library/Android/sdk/platform-tools/adb shell am force-stop com.example.videopokeradviser
~/Library/Android/sdk/platform-tools/adb shell am start -n com.example.videopokeradviser/.MainActivity
```

Force-stop before starting, or `am start` just re-foregrounds the running process and you
test the old code. To confirm what is actually installed, compare checksums - `adb shell pm
path <pkg>` then `md5sum` that against the local APK.

If the install fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, the debug keystore was
regenerated (it expires after a year); `adb uninstall com.example.videopokeradviser` first.

### ADB (testing & debugging)

ADB path: `~/Library/Android/sdk/platform-tools/adb`

```bash
# Logs for the recognition pipeline
adb logcat -d | grep "CardRecognitionService\|ClaudeVisionRecognizer"
adb logcat -c                                   # clear before a test run

# Push a test image into the gallery
adb push cards.jpg /sdcard/Pictures/
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
  -d file:///sdcard/Pictures/cards.jpg
```

### Test fixture

`cards.jpg` in the repo root is a 9/6 Jacks or Better screen showing **2♦ 8♠ 4♣ 4♦ 3♣**.
Correct strategy: **hold the pair of 4s** (positions 3 and 4).

## Testing Approach

- `ClaudeVisionResponseParserTest` — JSON → `Card` mapping, uncertainty, malformed replies.
  Pure JVM, no network.
- `PayTableReaderTest` — pay table rows → game and table, including money payouts, unlisted
  tables, unsupported games and incomplete reads.
- `StrategyEngineTest` — strategy correctness, independent of recognition.
- End-to-end: push `cards.jpg`, pick it from the gallery, confirm the hand and the hold advice.
- Failure path: photograph anything that is not a poker screen → retry screen → "Enter cards
  manually" → five "?" cards, filled in one after another.
- `GameVariantTest` — detected game label → `Game`, and which labels are refused.
- `BonusGameStrategyTest` — four-of-a-kind payouts by rank and kicker, and hands where the
  bonus games play differently, against hand-computed EVs.

## Package Structure

```
com.example.videopokeradviser/
├── ui/           Fragments (camera, results) and the card picker bottom sheet
├── recognition/  Vision API call
├── strategy/     Hand evaluation, optimal play, payout tables
├── model/        Card, Rank, Suit
└── utils/
```

## Dependencies of note

CameraX 1.4.2 · Material Components 1.12.0 · OkHttp 4.12.0 · kotlinx-serialization-json 1.6.2

No ML Kit, no Tesseract, no OpenCV — all removed with the old recognition pipeline.
The debug APK is about 12 MB (it is not minified; most of it is dex).

## Known issues / future work

- **Recognition requires connectivity.** Casino cell signal can be poor; the manual-entry
  fallback covers it, but an offline path would need a different approach.
- `latest_device_debug*/` and `latest_debug_cards/` hold 286 real casino card crops from
  July 2025. They are single-card crops, not full screens, so they cannot exercise the
  current full-frame pipeline directly — kept as reference material.
- **Ultimate X style machines are not caught.** Multipliers on a standard-looking table
  read as that table (e.g. Jacks or Better) and are played as such.
- **Wild card games** (Deuces Wild, Joker Poker) are unsupported; see "Supported games".
- **The evaluation set is small and mostly laptop screens.** Captures taken on the phone are
  under `/sdcard/Android/media/com.example.videopokeradviser/`: pull casino ones off,
  resize as `tools/recognition_eval.py` says, label them in `tools/eval_labels.json`, and
  rerun `--variant app`. Latency per scan has not been measured.
- **The network path has no automated tests** - deliberately, since they would cost money
  and need a key. `cards.jpg` through the gallery flow is the manual check.
- `targetSdk` is 34 while `compileSdk` is 36, deliberately: raising it brings Android 15
  edge-to-edge enforcement, which needs UI work.
- `CardRecognitionService` takes a `context` it no longer uses.
- The 13 MB Tesseract `eng.traineddata` is still in git history. Removing it needs a history
  rewrite and force-push, which would break existing clones; it is public data, so it stays.

### The failure mode to keep in mind

The recurring danger is not the model being wrong but being **confidently wrong** -
`certain: true` on a reversed hand, on a misread black suit. Confidence drives the review
warning, so when it fails to fire, bad advice looks exactly like good advice. Treat any
change to orientation, resolution, the prompt or the model as able to break that silently,
and measure it with `tools/recognition_eval.py` rather than by eye on one photo - the
errors are probabilistic, so run each capture several times.

## Development Best Practices

- Always build after making changes.
- Keep this file updated with major changes.
- Check off finished tasks in VIDEO_POKER_IMPLEMENTATION_PLAN.md.
