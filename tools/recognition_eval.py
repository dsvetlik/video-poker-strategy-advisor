#!/usr/bin/env python3
"""Measures a recognition prompt against captures with known hands.

The failure modes here are probabilistic - the same photo can read right twice and wrong
the third time - so a prompt or model change is judged over repeated runs, not by eye.

    tools/recognition_eval.py --variant app --runs 3
    tools/recognition_eval.py --variant app --only 2026-10-05-21-53-41-675 --runs 1 --show

Images come from eval_captures/ (gitignored; full-frame photos copied off the phone and
resized to what the app uploads: long edge 1568, JPEG quality 85, upright, no EXIF). Ground
truth is tools/eval_labels.json, keyed by file name. The API key is read from
local.properties, the same one the app is built with, so every call is billed to it.

Variants live in VARIANTS below.
"""
import argparse
import base64
import collections
import concurrent.futures
import json
import os
import sys
import time
import urllib.error
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CAPTURES = os.path.join(ROOT, "eval_captures")
LABELS = os.path.join(ROOT, "tools", "eval_labels.json")

RANKS = ["2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "A"]
SUITS = ["hearts", "diamonds", "clubs", "spades"]
SUIT_LETTER = {"hearts": "H", "diamonds": "D", "clubs": "C", "spades": "S"}

NULLABLE_STRING = {"anyOf": [{"type": "string"}, {"type": "null"}]}
NULLABLE_INT = {"anyOf": [{"type": "integer"}, {"type": "null"}]}

CARDS_PROPERTY = {
    "type": "array",
    "items": {
        "type": "object",
        "properties": {
            "rank": {"type": "string", "enum": RANKS},
            "suit": {"type": "string", "enum": SUITS},
            "certain": {"type": "boolean"},
        },
        "required": ["rank", "suit", "certain"],
        "additionalProperties": False,
    },
}


def schema(extra_properties):
    properties = {"cards": CARDS_PROPERTY}
    properties.update(extra_properties)
    return {
        "type": "object",
        "properties": properties,
        "required": list(properties),
        "additionalProperties": False,
    }


BASELINE = {
    "model": "claude-haiku-4-5",
    "system": "You read casino video poker screens. Identify the five dealt cards, left to right.",
    "prompt": (
        "Identify the 5 cards in the dealt hand, in left-to-right order. "
        "Ignore any cards shown in advertisements, the pay table, or on neighbouring machines. "
        "Also report the pay table if it is legible (for example \"9/6 Jacks or Better\" - the "
        "full house and flush payouts per coin) and the game variant. "
        "Set certain=false for any card you are not fully sure of."
    ),
    "schema": schema({"paytable": NULLABLE_STRING, "game_variant": NULLABLE_STRING}),
}



def app_game(label):
    """GameVariant.fromLabel() from the app, so the baseline is scored as the app would act."""
    if not label:
        return None
    words = " ".join("".join(ch if ch.isalpha() else " " for ch in label.lower()).split())
    if any(w in words for w in ["wild", "deuces", "joker", "tens or better", "super", "plus", "aces", "ultimate"]):
        return None
    for phrase, game in [
        ("triple double bonus", "TRIPLE_DOUBLE_BONUS"), ("triple bonus", None),
        ("double double bonus", "DOUBLE_DOUBLE_BONUS"), ("double bonus", "DOUBLE_BONUS"),
        ("bonus poker deluxe", "BONUS_POKER_DELUXE"), ("bonus deluxe", "BONUS_POKER_DELUXE"),
        ("bonus", "BONUS_POKER"), ("jacks or better", "JACKS_OR_BETTER"),
    ]:
        if phrase in words:
            return game
    return None


def baseline_machine(reply):
    """The game and full house / flush the app would end up playing by, as it does today."""
    import re
    game_label = reply.get("game_variant") or (reply.get("paytable") if app_game(reply.get("paytable")) else None)
    found = re.search(r"(\d{1,2})\s*/\s*(\d{1,2})", reply.get("paytable") or "")
    return {
        "game": app_game(game_label),
        "full_house": int(found.group(1)) if found else None,
        "flush": int(found.group(2)) if found else None,
    }


def baseline_expected(table):
    return {"game": table["game"], "full_house": table["pays"].get("full_house"),
            "flush": table["pays"].get("flush")}


BASELINE["machine"] = baseline_machine
BASELINE["expected"] = baseline_expected

HANDS = [
    "royal_flush", "straight_flush", "kicker_bonus_four_aces", "kicker_bonus_four_2s_3s_4s",
    "four_aces", "four_2s_3s_4s", "four_5s_to_kings", "four_of_a_kind", "full_house", "flush",
    "straight", "three_of_a_kind", "two_pair", "jacks_or_better", "other",
]

PAY_TABLE_PROPERTY = {
    "type": "array",
    "items": {
        "type": "object",
        "properties": {"hand": {"type": "string", "enum": HANDS}, "pays": {"type": "number"}},
        "required": ["hand", "pays"],
        "additionalProperties": False,
    },
}

CARDS_PROMPT = (
    "Identify the 5 cards in the dealt hand, in left-to-right order. "
    "Ignore any cards shown in advertisements, the pay table, or on neighbouring machines. "
    "Set certain=false for any card you are not fully sure of."
)

PAY_TABLE_PROMPT = (
    "\n\nThen read the pay table, top to bottom. For every row give the hand and the number "
    "printed in the first payout column (the lowest bet), exactly as printed. Do not skip "
    "rows. Four of a kind is often split into several rows by rank and by kicker - use the "
    "matching hand for each, and four_of_a_kind only for a single row covering every rank. "
    "The kicker_bonus hands are only for a row that itself names the fifth card, such as "
    "\"aces with 2, 3, 4\"; a plain \"4 aces\" or \"4 2s, 3s, 4s\" row is four_aces or "
    "four_2s_3s_4s. "
    "Use other for any row that is not in the list, such as four of a kind in jacks, queens "
    "and kings, or a hand involving wild cards. Return an empty list if no pay table is "
    "legible. game_name is the name of the game as the machine labels it, if it does; the "
    "last row of the pay table is a hand, not the game's name."
)


def rows_machine(reply):
    """Payouts per coin by hand, which is what the app would build its pay table from."""
    rows = reply.get("pay_table") or []
    if any(row["hand"] == "other" for row in rows):
        return {"other": True}
    pays = {row["hand"]: row["pays"] for row in rows}
    unit = pays.get("jacks_or_better")
    if not unit:
        return {"unreadable": True}
    pays.pop("royal_flush", None)
    return {hand: (round(value / unit) if abs(value / unit - round(value / unit)) < 1e-6 else value / unit)
            for hand, value in pays.items()}


def rows_expected(table):
    return {"other": True} if table.get("other") else dict(table["pays"])


def rows_variant(prompt, cards_property=CARDS_PROPERTY, model="claude-haiku-5-5"):
    return {
        "model": model,
        "system": "You read casino video poker screens: the five dealt cards and the pay table.",
        "prompt": prompt + PAY_TABLE_PROMPT,
        "schema": {
            "type": "object",
            "properties": {"cards": cards_property, "game_name": NULLABLE_STRING,
                           "pay_table": PAY_TABLE_PROPERTY},
            "required": ["cards", "game_name", "pay_table"],
            "additionalProperties": False,
        },
        "machine": rows_machine,
        "expected": rows_expected,
    }


# "app" is what ships: keep its prompt, schema and model identical to
# ClaudeVisionRecognizer.kt so that its numbers describe the app. "old_app" is the prompt and
# model the app used until Oct 2026, kept as the baseline the change was judged against.
#
# Tried and dropped (Oct 2026, Haiku): telling the model how a spade differs from a club made
# no difference to spade->club errors (12/345 against 13/345), and asking for the symbol's
# shape before the suit made them worse (18/345).
VARIANTS = {
    "app": rows_variant(CARDS_PROMPT, model="claude-haiku-5-5"),
    "app_sonnet_5_5": rows_variant(CARDS_PROMPT, model="claude-sonnet-5-5"),
    "app_haiku_4_5": rows_variant(CARDS_PROMPT, model="claude-haiku-4-5"),
    "old_app": BASELINE,
}


def api_key():
    with open(os.path.join(ROOT, "local.properties")) as f:
        for line in f:
            if line.startswith("ANTHROPIC_API_KEY="):
                return line.split("=", 1)[1].strip()
    sys.exit("ANTHROPIC_API_KEY not found in local.properties")


def call(variant, image_path, key):
    with open(image_path, "rb") as f:
        image = base64.b64encode(f.read()).decode()
    body = {
        "model": variant["model"],
        "max_tokens": variant.get("max_tokens", 4096),  # as in the app; thinking counts against it
        "system": variant["system"],
        "messages": [{
            "role": "user",
            "content": [
                {"type": "image", "source": {"type": "base64", "media_type": "image/jpeg", "data": image}},
                {"type": "text", "text": variant["prompt"]},
            ],
        }],
        "output_config": {"format": {"type": "json_schema", "schema": variant["schema"]}},
    }
    request = urllib.request.Request(
        "https://api.anthropic.com/v1/messages",
        data=json.dumps(body).encode(),
        headers={"x-api-key": key, "anthropic-version": "2023-06-01", "content-type": "application/json"},
    )
    for attempt in range(4):
        try:
            with urllib.request.urlopen(request, timeout=90) as response:
                payload = json.load(response)
        except urllib.error.HTTPError as e:
            detail = e.read().decode()[:300]
            if e.code not in (429, 500, 502, 503, 529) or attempt == 3:
                return {"error": f"HTTP {e.code}: {detail}"}, {}
            time.sleep(3 * (attempt + 1))
            continue
        except Exception as e:  # network trouble
            if attempt == 3:
                return {"error": repr(e)}, {}
            time.sleep(2)
            continue
        # A reply the app could not use is a result, not something to retry: retrying here
        # once hid replies cut off at max_tokens, which the app showed as failed scans.
        usage = payload.get("usage", {})
        if payload.get("stop_reason") == "max_tokens":
            return {"error": "cut off at max_tokens"}, usage
        try:
            text = next(b["text"] for b in payload["content"] if b["type"] == "text")
            return json.loads(text), usage
        except Exception as e:
            return {"error": f"unusable reply: {e!r}"}, usage


def card_text(card):
    return f"{card['rank']}{SUIT_LETTER[card['suit']]}"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--variant", default="app", choices=sorted(VARIANTS))
    parser.add_argument("--runs", type=int, default=5)
    parser.add_argument("--only", help="capture name (without .jpg) to run on its own")
    parser.add_argument("--show", action="store_true", help="print every raw reply")
    parser.add_argument("--out", help="write every reply to this JSON file")
    args = parser.parse_args()

    with open(LABELS) as f:
        label_file = json.load(f)
    labels, tables = label_file["captures"], label_file["tables"]
    names = [args.only] if args.only else sorted(labels)
    variant = VARIANTS[args.variant]
    key = api_key()

    jobs = [(name, run) for name in names for run in range(args.runs)]
    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        replies = list(pool.map(
            lambda job: call(variant, os.path.join(CAPTURES, job[0] + ".jpg"), key), jobs))

    stats = collections.Counter()
    confusions = collections.Counter()
    machine_wrong = collections.Counter()
    machine_seen = collections.Counter()
    records = []
    for (name, run), (reply, usage) in zip(jobs, replies):
        truth = labels.get(name, {})
        records.append({"capture": name, "run": run, "reply": reply})
        stats["input_tokens"] += usage.get("input_tokens", 0)
        stats["output_tokens"] += usage.get("output_tokens", 0)
        stats["max_output_tokens"] = max(stats["max_output_tokens"], usage.get("output_tokens", 0))
        if args.show:
            print(name, json.dumps(reply))
        if "error" in reply:
            stats["errors"] += 1
            print(f"{name} run {run}: {reply['error']}")
            continue

        stats["replies"] += 1
        expected = truth.get("cards")
        got = [card_text(c) for c in reply.get("cards", [])]
        if expected:
            stats["hands"] += 1
            wrong = []
            if len(got) != 5:
                wrong.append(f"{len(got)} cards")
            for want, have, card in zip(expected, got, reply.get("cards", [])):
                stats["cards"] += 1
                if want == have:
                    continue
                stats["cards_wrong"] += 1
                stats["wrong_flagged" if not card["certain"] else "wrong_certain"] += 1
                kind = "rank" if want[:-1] != have[:-1] else "suit"
                stats[f"{kind}_wrong"] += 1
                if kind == "suit":
                    confusions[f"{want[-1]}->{have[-1]}"] += 1
                wrong.append(f"{want}->{have}{'' if card['certain'] else '?'}")
            if wrong:
                stats["hands_wrong"] += 1
                print(f"{name} run {run}: {' '.join(wrong)}")

        # What the variant makes of the machine, compared field by field.
        if "table" in truth and "machine" in variant:
            want = variant["expected"](tables[truth["table"]])
            have = variant["machine"](reply)
            stats["machines"] += 1
            diffs = [f"{k} {have.get(k)!r} (want {want.get(k)!r})"
                     for k in sorted(set(want) | set(have)) if want.get(k) != have.get(k)]
            if diffs:
                stats["machines_wrong"] += 1
                machine_wrong[truth["table"]] += 1
                print(f"{name} run {run} [{truth['table']}]: " + ", ".join(diffs))
            machine_seen[truth["table"]] += 1

    if args.out:
        with open(args.out, "w") as f:
            json.dump(records, f, indent=1)

    print(f"\n{args.variant} ({variant['model']}): {stats['replies']} replies, {stats['errors']} errors")
    if stats["hands"]:
        print(f"  hands wrong   {stats['hands_wrong']}/{stats['hands']}")
        print(f"  cards wrong   {stats['cards_wrong']}/{stats['cards']}"
              f"  (rank {stats['rank_wrong']}, suit {stats['suit_wrong']})")
        print(f"  wrong at certain=true {stats['wrong_certain']}, flagged {stats['wrong_flagged']}")
        if confusions:
            print("  suit confusions " + ", ".join(f"{k} x{v}" for k, v in confusions.most_common()))
    if stats["machines"]:
        print(f"  machine wrong {stats['machines_wrong']}/{stats['machines']}  ("
              + ", ".join(f"{t} {machine_wrong[t]}/{machine_seen[t]}" for t in sorted(machine_seen)) + ")")
    print(f"  tokens in/out {stats['input_tokens']}/{stats['output_tokens']}"
          f"  (largest reply {stats['max_output_tokens']})")


if __name__ == "__main__":
    main()
