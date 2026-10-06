# Video Poker Strategy Advisor

An Android app that reads a video poker hand from a photo and tells you which cards to hold.
Photograph the machine's screen; the app identifies the five dealt cards, the game and the
pay table, and recommends the hold with the highest expected value.

## What it does

1. **Capture.** Take a photo of the screen, or pick one from the gallery.
2. **Read.** The whole photo goes to the Claude vision API, which returns the five cards,
   the game and the pay table.
3. **Advise.** The app computes the exact expected value of all 32 possible holds and shows
   the best one on the cards themselves: held cards are marked HOLD, discards are dimmed.

The results screen also shows the detected game and pay table with its return under perfect
play, the expected value of the recommended hold, where that value comes from, and the next
three best holds with how much each gives up.

If a card was read wrong, tap it and pick the right rank and suit; the advice updates
immediately. Cards the model was unsure about are flagged. If the photo cannot be read at
all, you can retry, take another photo, or enter the hand by hand.

## Supported games

Jacks or Better, Bonus Poker, Bonus Poker Deluxe, Double Bonus, Double Double Bonus and
Triple Double Bonus. The app detects the game on screen; for anything else (Deuces Wild,
Joker Poker and other variants) it says so and gives no advice rather than advice for the
wrong game. "Change game" on the results screen corrects a misread game or pay table.

Pay tables are read off the machine and the strategy follows them. Return with perfect
play, by full house / flush payout:

| Game | Pay tables |
|---|---|
| Jacks or Better | 9/6 99.54% · 9/5 98.45% · 8/6 98.39% · 8/5 97.30% · 7/5 96.15% · 6/5 95.00% |
| Bonus Poker | 8/5 99.17% · 7/5 98.01% · 6/5 96.87% |
| Bonus Poker Deluxe | 9/6 99.64% · 9/5 98.55% · 8/6 98.49% · 8/5 97.40% · 7/5 96.25% · 6/5 95.36% |
| Double Bonus | 10/7 100.17% · 10/6 98.88% · 9/7 99.11% · 9/6 97.81% |
| Double Double Bonus | 10/6 100.07% · 9/6 98.98% · 9/5 97.87% · 8/5 96.79% · 7/5 95.71% · 6/5 94.66% |
| Triple Double Bonus | 9/7 99.58% · 9/6 98.15% · 9/5 97.02% · 8/5 95.97% |

The game is identified from the pay table itself, not from its name on screen. A pay table
that is not in this list is played as read, without a return figure. One that cannot be
read falls back to the game's usual table and the screen says so. The returns are computed exactly by
`tools/paytable_return.c`.

## Requirements

- Android 5.0 (API 21) or later, with a camera
- An internet connection for card recognition
- An Anthropic API key
- Java 17 and the Android SDK to build

## Setup

Clone the repository and put your API key in `local.properties` in the project root. The
file is gitignored.

```properties
ANTHROPIC_API_KEY=sk-ant-...
```

Then build and install:

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Without a key the app still runs, but recognition fails with "API key not configured" and
you have to enter hands manually.

**Do not distribute builds.** The key is compiled into the APK and can be recovered from it.
This is a personal-use app.

### Cost and privacy

Each scan is one API call to `claude-sonnet-5-5`, an estimated 1 to 2 cents. The photo you take
is sent to the Anthropic API; nothing else leaves the device, and the app stores no history.

## Using it

- Fit the whole machine screen in the frame, including the pay table.
- Landscape gives each card about twice the pixels, but portrait works too.
- **Glance at the cards before trusting the advice.** The known weak spot is spades versus
  clubs, which the model occasionally confuses without flagging it. Ranks have been reliable.
- Casino signal can be poor. If a read fails, manual entry takes three taps per card.

## How the advice is computed

For each of the 32 ways to hold or discard five cards, the app enumerates every possible
draw from the 47 unseen cards, scores each outcome against the machine's pay table, and
averages. The hold with the highest expected value is the recommendation. Nothing is looked
up from a strategy chart, so the advice adapts to the pay table: on a 6/5 machine, for
example, some four-card flush draws give way to three to a royal.

This takes about 63 ms per hand on a phone.

## Project structure

```
app/src/main/java/com/example/videopokeradviser/
├── ui/           Camera and results screens, card picker bottom sheet
├── recognition/  Claude vision API call and response parsing
├── strategy/     Hand evaluation, exact expected value, pay tables
├── model/        Card, Rank, Suit
└── utils/        EXIF-aware photo decoding
tools/
└── paytable_return.c   Exact optimal-play return for a pay table
```

Built with Kotlin, XML Views with Material 3, CameraX, OkHttp and kotlinx-serialization.

## Development

```bash
./gradlew test           # unit tests (no network, no API key needed)
./gradlew assembleDebug  # debug APK
```

The unit tests cover response parsing, pay table and game detection, and strategy
correctness. Nothing in the test suite calls the live API. For an end-to-end check,
`cards.jpg` in the repo root is a 9/6 Jacks or Better screen showing 2♦ 8♠ 4♣ 4♦ 3♣; the
correct play is to hold the pair of fours.

`CLAUDE.md` has the architecture notes and the reasoning behind them. `HANDOFF.md` lists
what is still open.

## History

Earlier versions recognised cards with OpenCV region detection, template matching and
Tesseract OCR, and never got past 30 to 40% accuracy. That stack was replaced by the vision
API in October 2026, and the strategy lookup table was replaced by exact expected value.
The old code is in the git history.

## Known limitations

- Wild card games (Deuces Wild, Joker Poker) are not supported.
- Recognition needs connectivity.
- Spades and clubs are occasionally confused at full confidence.
- The API key is embedded in the build.

## License

No license has been chosen yet.

## Acknowledgments

- Wizard of Odds, whose published strategy and return figures the engine was checked against
- Anthropic's Claude for card recognition
- Android CameraX
