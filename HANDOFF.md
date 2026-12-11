# Handoff — October 2026

State of the project after replacing card recognition, plus what I'd fix next and why.
Written for picking this up cold (including in a hotel room next week).

## Where things stand

The app works end to end. Photograph a video poker screen, it reads the five cards and
recommends which to hold. Recognition is a single Claude vision API call on the full frame.

Confirmed working on device: both the gallery path and live camera capture, in landscape
and portrait, against a laptop screen running freeslots.com.

### What changed this session

The old recognition stack — template matching plus Tesseract OCR, ~30-40% accuracy — is
gone, along with OpenCV. Net diff for the rewrite: **+927 / −5,067**, APK **64.3 MB → 7.4 MB**.
Details and rationale are in CLAUDE.md; this file covers only what's still open.

Three bugs were found and fixed along the way, each worth knowing about because each was
invisible from the code alone:

1. **Card region detection was never "100% accurate"** despite a year of documentation
   saying so. Measured over 33 real captures, 13 (~39%) crop sets were wrong — the pay table
   returned as "card 0", fragments of banner ads treated as cards, the fifth card missing.
   This very likely contributed to the template-matching failure that stalled the project:
   the matcher was being fed advertisements and scored against them.
2. **Photos were sent sideways.** `BitmapFactory.decode*` ignores EXIF rotation, and
   `targetRotation` was never updated, so EXIF read `6` no matter how the phone was held.
   A portrait photo produced the hand **exactly reversed, 3 runs out of 3** — while reporting
   `certain: true` every time, so nothing flagged it.
3. **16 KB page size crash dialog** on Android 17. CameraX 1.3.1 ships a 4 KB-aligned native
   library; 1.4.0 is the first aligned release.

## What I'd fix next, in priority order

### P0 — The app gives Jacks or Better advice on every machine

`JacksOrBetterStrategy` is the only strategy implemented. `StrategyEngine` has no concept of
a game variant. Sit down at Deuces Wild, Double Bonus, or Double Double Bonus and the app
will confidently recommend Jacks or Better holds, which are **materially wrong** for those
games — and nothing in the UI suggests anything is amiss.

This is the highest-value fix because it is a correctness problem that presents as a working
app, and it is cheap: the vision call **already returns `game_variant`**, and it is currently
only written to the log (`CardRecognitionService.kt:64`).

Minimum viable fix — plumb `gameVariant` through to `ResultsFragment` the same way
`detected_paytable` already is, and refuse to show a recommendation when it isn't a Jacks or
Better variant, saying so plainly. Proper fix: implement the other strategy tables.

Do this one before the casino.

**Partly done (Oct 2026):** the detected game and pay table are now shown at the top of the
results screen, with a warning when the game is not Jacks or Better. The advice is still
shown underneath the warning rather than withheld, and no other strategy exists yet.

**Mostly done (Oct 2026, branch `other-game-support`):** Bonus Poker, Bonus Poker Deluxe,
Double Bonus, Double Double Bonus and Triple Double Bonus are supported - `PayoutTable` and
`HandScorer` now pay four of a kind by rank and kicker, and exact EV does the rest. Advice
is withheld for any other game, and "Change game" on the results screen overrides the
detection. Returns for all 29 presets come from `tools/paytable_return.c` and match the
published figures (e.g. 8/5 Bonus 99.1660%, 10/7 Double Bonus 100.1725%, 9/6 Double Double
Bonus 98.9808%).

Still open:
- **Deuces Wild and Joker Poker.** Wild cards need their own scorer and categories (and
  Joker a 53-card deck); the pay tables also vary in more rows than full house / flush.
- ~~Does the model name bonus games correctly?~~ Measured: it did not (52 of 60 runs wrong
  on bonus machines). Fixed by reading the pay table rows; see the recognition section.
- ~~Pay tables are matched by full house / flush only.~~ The whole table is read now, so
  9/6/4 Double Bonus is played as itself.
- **The model may not report the pay table numbers.** On a Double Double Bonus capture
  (vegasslotsonline.com, 9/6 clearly legible) the pay table label came back as just
  "Double Double Bonus", with no full house / flush figures, so the app fell back to the
  game's usual table. That was right by luck; on an 8/5 machine it would play by the wrong
  table under an "Assuming 9/6" note. One capture, raw reply not seen (inferred from the
  results screen). Likely cause: the prompt asks for a free-text label with a Jacks or
  Better example. Fix to try: ask for full house and flush per-coin payouts as their own
  schema fields, or read the whole table. Measure it together with the black-suit work.
- Seen on the phone: detection of Double Double Bonus, the pay table line, and the
  duplicate-card check (two spades read as clubs gave J♣ twice). The game chooser and the
  no-advice state for an unsupported game have still not been exercised on the phone.

Also fixed on this branch: **photos taken in landscape with auto-rotate off were sent
sideways** (rotation came from the display, which then always reads portrait). 6s and 9s
swapped. Rotation now comes from the accelerometer; confirmed on one capture.

### Pay table returns were wrong (fixed Oct 2026)

`PayoutTable.getExpectedReturn()` had 99.24% for 8/5 and 96.27% for 7/5, plus an invented
formula for unknown tables. The figures are now computed exactly (best of 32 holds over all
2,598,960 deals): 9/6 99.5439%, 9/5 98.4498%, 8/6 98.3927%, 8/5 97.2984%, 7/5 96.1472%,
6/5 94.9961%. Unknown tables return null. These figures were display-only; hold advice
always came from the payouts themselves and was not affected.

### Recognition: model and pay table reading changed (Oct 2026, branch `recognition-accuracy`)

Both recognition problems below were measured with `tools/recognition_eval.py` on 23
captures and turned out to be mostly model strength. The app now uses `claude-haiku-5-5`
(Sonnet 5.5 for two days before it came out) and reads the pay table row by row; `PayTableReader` builds the table from the rows, so the
game no longer depends on a name on screen. Figures and the full reasoning are in CLAUDE.md.

| | Hands wrong | Machine wrong, bonus games |
|---|---|---|
| before (Haiku, name + label) | 17/115 | 52/60 |
| Sonnet 5.5, rows | 0/69 | 3/36 |
| now (Haiku 5.5, rows) | 0/69 | 0/36 |

Still open here:
- **The evaluation set is small and mostly laptop screens** (11 distinct hands, two photos
  of a real IGT machine). Casino testing is planned; pull those captures off the phone
  (`/sdcard/Android/media/com.example.videopokeradviser/`), resize as the script's docstring
  says, label them in `tools/eval_labels.json`, and rerun `--variant app`.
- Run end to end on the phone against a laptop screen with Sonnet 5.5 and several games:
  worked well. Haiku 5.5 has only been through the script so far.
- **Speed is not measured.** Cost is under a tenth of a cent per scan on Haiku 5.5.
- A game name that marks a different game on a standard-looking table (Ultimate X style
  multipliers) is not caught: the table reads as Jacks or Better and is played as such.

### P0 — Spades and clubs get confused, with full confidence (addressed above)

At photo resolution the two black suits differ mainly in the stem. On an otherwise good
landscape photo, one run in three read `3♠` as `3♣`, at `certain: true` — so no Fix button.
Ranks have been reliable throughout; red/black is reliable; ♠ vs ♣ is the weak point.

Worth trying, cheapest first:
- Add an instruction to the prompt to look twice at black suits specifically.
- Raise `MAX_LONG_EDGE` above 1568 and compare (needs measuring — the API downsamples
  above that, so it may do nothing).
- Try `claude-sonnet-5-5` on a black-suit test set and compare cost against accuracy.

There are 286 real card crops in `latest_device_debug*/` (gitignored, local only) plus 152
full-frame captures on the phone under `/sdcard/Android/media/com.example.videopokeradviser/`.
That is enough to measure a change rather than guess at it.

### ~~P1 — The displayed expected value is a sentinel~~ (fixed Oct 2026)

`RecommendationEngine` used to assign `1000.0` to the optimal hold purely so it would sort
first, and that number was displayed verbatim as "Expected value: 1000.00 coins" while the
alternatives list showed correct figures for the very same hold. Two EV systems disagreeing:
the headline came from hand-wavy ranking scores (1000 / 5.0 / 1.0), the alternatives from
the real `ExpectedValueCalculator`.

Now every combination carries a real computed EV, and the hold the table picked is placed at
the head of the list explicitly rather than being sorted there — so the recommendation cannot
silently change if a computed EV ranks something else higher. On `5♦ 5♣ 5♥ J♥ 3♠` the UI now
reads "Expected value: 4.45 coins". Costs 0.15 ms per recommendation.

Covered by `ExpectedValueDisplayTest`. A related bug went with it: the alternatives list did
`drop(1)` on an EV-sorted list, assuming the recommended hold always ranked highest by
computed EV; it now filters that hold out by position.

### ~~P0 — Replace the strategy table with exact EV maximisation~~ (done Oct 2026)

Now that expected value is computed exactly and quickly (all 32 holds in 63 ms), the lookup
table is no longer the only option for *deciding* the hold — and it is measurably not optimal.

Cross-checked over 300 random hands against exact EV:

| | |
|---|---|
| table agrees with the best-EV hold | 289 / 300 (96.3%) |
| disagrees | 11 |
| average cost when it disagrees | 0.043 coins |

The disagreements are genuine gaps in the simplified strategy, mostly "4 to an inside
straight with 3 high cards" (e.g. `9♦ A♠ K♦ J♣ 10♠` — the table holds A-K-J, the better play
is the 10-J-K-A inside straight draw) and 3-to-a-flush cases. This is the documented cost of
the Wizard of Odds *simple* strategy, 99.46% versus 99.54% optimal — not a bug.

Two reasons to switch anyway:

1. It would play optimally rather than near-optimally.
2. **`OptimalStrategyTable` is hard-coded for 9/6.** The app now detects the machine's actual
   pay table and feeds it to `StrategyEngine`, but the lookup table cannot respond to it —
   on an 8/5 or 7/5 machine the advice is subtly wrong in exactly the spots where flush and
   full house payouts change the right play. Exact EV adapts automatically, because it reads
   the payouts.

**Done.** The hold is now the maximum-EV hold, and `OptimalStrategyTable` has been deleted.
Two `StrategyEngineTest` expectations encoded the table's mistakes and were corrected, each
with the reasoning and the EV figures in a comment:

- `7♥ 7♠ A♥ K♥ Q♥` — three to a royal (1.3867) beats four to a flush (1.3404). The table
  held the four-flush.
- `8♥ 9♠ J♦ Q♣ A♥` — hold the two *lowest* unsuited high cards, J-Q (0.4884), not all three
  (0.4681). The table held all three.

Both corrections agree with the published strategy ordering, so exact EV matches Wizard's
documented rules more faithfully than the "simple strategy" table did.

Ties are broken toward drawing: four aces plus a kicker returns 25 either way, and discarding
the kicker is both conventional and the hold that gains value under kicker-bonus variants.

Pay table sensitivity is now real. Over 400 random hands, 9/6 and 6/5 advise differently on
3 — all marginal flush decisions, e.g. `K♠ A♠ 10♠ Q♥ 7♠` holds the four-flush on 9/6 but
switches to three-to-a-royal on 6/5, since a 6/5 flush does not pay enough to chase.

### ~~P1 — README.md still documents the deleted architecture~~ (rewritten Oct 2026)

### P2 — Smaller items

- **No offline path worth the name.** Recognition needs connectivity; casino signal is often
  poor. Manual entry exists as a fallback but requires five corrections by hand.
- ~~**No retry.**~~ Done Oct 2026: a failed read offers try again, manual entry, or a new photo.
- **Kotlin 1.9 → 2.x** would unlock CameraX 1.6.x. Not needed; 1.4.2 fixed the alignment
  problem. This is the kind of upgrade to do when nothing depends on it.
- ~~**`.git` is 502 MB.**~~ Fixed Oct 2026, and the diagnosis here was wrong. Real history
  was only ever about 16 MB. The rest was one abandoned July 2025 commit that included the
  OpenCV SDK, kept alive by the local reflog and never pushed. Expiring the reflog and
  running `git gc --prune=now` took `.git` to 15 MB with no history rewrite. The 13 MB
  `eng.traineddata` blob is still in history; removing it would mean a force-push.
- **`CardRecognitionService` takes a `context` parameter it no longer uses.**
- **`targetSdk` is 34** while `compileSdk` is 36. Deliberate — bumping targetSdk brings
  Android 15 edge-to-edge enforcement, which would need UI work.

## Working on this

Build, install, and launch are in CLAUDE.md. Two traps worth repeating:

- **Always `force-stop` before `am start`**, or Android re-foregrounds the running process
  and you test the old build while everything looks like it worked.
- **Verify what is actually installed** by comparing `md5` of the local APK against
  `adb shell pm path` + `md5sum`. Cheap, and it catches the above.

### Measuring a recognition change

Do not evaluate a prompt or model change by eye on one photo. The failure modes here are
probabilistic — the black-suit error showed up once in three runs on the same image. Run the
same input several times and compare, and prefer images with known ground truth.

A capture reads for under a tenth of a cent on Haiku 5.5 (about a cent on Sonnet 5.5), so a
full 23-capture, 3-run pass costs about five cents.

### Testing

`./gradlew test` — 63 unit tests, all passing. They cover JSON mapping, uncertainty handling,
malformed replies, pay table matching, and strategy correctness. Nothing exercises the live
API; that is deliberate, since it would cost money and need a key, but it means **the network
path has no automated coverage**. The fixture `cards.jpg` plus the gallery flow is the
manual substitute.

## The thing to keep in mind

The recurring failure mode in this project is not the model being wrong. It is the model
being **confidently wrong** — `certain: true` on a reversed hand, on a misread black suit.
The confidence flag drives the Fix button, so when it fails to fire, bad advice reaches the
user looking exactly like good advice.

Treat any change that touches orientation, resolution, cropping, or the prompt as capable of
breaking that silently, and measure it rather than eyeballing it.
