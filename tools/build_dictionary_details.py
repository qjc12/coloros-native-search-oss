#!/usr/bin/env python3
"""Build the fuller offline word-detail asset from pinned regular ECDICT.

Get the CSV linked in assets/ECDICT-LICENSE.txt (not ECDICT-ultimate), then:
  python3 tools/build_dictionary_details.py assets/offline_words.tsv.gz /path/to/ecdict.csv assets/word_details.tsv.gz

The forward/reverse files are independent and unchanged. This generator keeps
only headwords already in the forward asset. Each detail line is UTF-8:
  word <TAB> Chinese senses <TAB> English definitions <LF>
Either text column can be empty. Within either column the two literal characters
backslash+n separate original sense/definition lines. No HTML or actual tabs
are retained in a text column. This is an excerpt, not a complete dictionary.

ECDICT is MIT; see assets/ECDICT-LICENSE.txt for the unmodified license text
and upstream revision. This detail asset additionally excerpts the original
translation and definition fields; no examples, lexicon tags, or frequencies
are distributed. ECDICT's term-by-term upstream provenance is not available.
"""
from __future__ import annotations

import argparse
import csv
import gzip
import hashlib
import html
import re
import unicodedata
from pathlib import Path

PINNED_CSV = "d1ecbdf9ee2b920afb6f430ca6b6bb9f559588cf0dff86e04bd255f9390843cc"
HEADWORD = re.compile(r"[a-z]+(?:['-][a-z]+)*\Z")
HAN = re.compile(r"[\u3400-\u9fff]")
EN_LETTERS = re.compile(r"[a-z]{2,}", re.I)
BREAKS = re.compile(r"\\r\\n|\\n|\\r|[\r\n\u0085\u2028\u2029]+|<br\s*/?>", re.I)
HTML_TAG = re.compile(r"</?[a-z][^<>]{0,64}>", re.I)
MARKERS = re.compile(r"^(?:source|tag|frequency|collins|oxford|bnc|frq|example|例句|词源)\s*[:：=]", re.I)
POS = re.compile(r"^((?:a|adj|ad|adv|n|v|vt|vi|r|s|prep|pron|conj|interj|int|aux|num|abbr|pl)\.|"
                 r"(?:adj|adv|n|v|vt|vi|r|s|prep|pron|conj|interj|int|aux|num|abbr|pl))(?=\s)\s*", re.I)
MAX_ZH_CHARS = 310
MAX_EN_CHARS = 310


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as f:
        for data in iter(lambda: f.read(1 << 20), b""):
            digest.update(data)
    return digest.hexdigest()


def strip_noise(line: str) -> str:
    # Input strings are data, never evaluated. Flatten spacing and strip HTML
    # tags so the same asset is safe to show as plain text.
    line = HTML_TAG.sub("", line)
    line = line.replace(r"\t", " ").replace("\xa0", " ")
    line = "".join(" " if unicodedata.category(c).startswith("C") else c for c in line)
    return " ".join(line.split())


def normalize_pos(line: str) -> tuple[str, str]:
    match = POS.match(line)
    if not match:
        return "", line
    marker = match[1].lower().rstrip(".")
    marker = {"a": "adj", "s": "adj", "ad": "adv", "r": "adv"}.get(marker, marker)
    return marker, f"{marker}. {line[match.end():]}"


def excerpt(line: str, limit: int, zh: bool) -> str:
    if len(line) <= limit:
        return line
    chunk = line[:max(1, limit - 1)]
    if zh:
        cut = max(chunk.rfind(c) for c in "，,；;。")
    else:
        cut = chunk.rfind(" ")
    if cut > len(chunk) * 0.65:
        chunk = chunk[:cut]
    return chunk.rstrip(" ，,；;:.") + "…"


def details(value: str, zh: bool, limit: int, sense_max: int) -> str:
    choices: list[tuple[str, str]] = []
    seen: set[str] = set()
    for original in BREAKS.split(html.unescape(value)):
        line = strip_noise(original)
        if not line or MARKERS.search(line):
            continue
        pos, line = normalize_pos(line)
        content = line.split(". ", 1)[1] if pos else line
        has_language = HAN.search(content) if zh else EN_LETTERS.search(content)
        if not has_language:
            continue
        key = line.casefold()
        if key not in seen:
            seen.add(key)
            choices.append((pos, line))
    if not zh and sense_max == 3 and len(choices) >= 3:
        # Keep a third definition if it adds a new part of speech, or if three
        # short definitions fit comfortably. Repeated long senses dominate
        # the compressed size and are a poor fit for a quick-lookup card.
        first = choices[:2]
        cited_pos = {x[0] for x in first if x[0]}
        alternate = next((x for x in choices[2:] if x[0] and x[0] not in cited_pos), None)
        if alternate is not None and sum(len(x[1]) for x in first) <= 170:
            choices = first + [alternate]
        elif sum(len(x[1]) for x in choices[:3]) > 180:
            choices = first
    selected: list[str] = []
    room = limit
    for _, line in choices[:sense_max]:
        if selected and room < (28 if zh else 45):
            break
        cap = min(145 if zh else 160, room)
        line = excerpt(line, cap, zh)
        # If an unusual entry starts with a long foreign text or tag, skip a
        # Chinese line with no Chinese after truncating it.
        if zh and not HAN.search(line):
            continue
        selected.append(line)
        room -= len(line) + 2
    return r"\n".join(selected)


def load_keys(forward: Path) -> set[str]:
    words = set()
    with gzip.open(forward, "rt", encoding="utf-8", newline="") as inp:
        for line in inp:
            word = line.split("\t", 1)[0]
            if not HEADWORD.fullmatch(word) or word in words:
                raise ValueError(f"Invalid or duplicate forward headword: {word!r}")
            words.add(word)
    return words


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("forward", type=Path)
    parser.add_argument("csv", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()

    if sha256(args.csv) != PINNED_CSV:
        parser.error("ECDICT CSV digest mismatch; use the pinned source.")
    words = load_keys(args.forward)

    records: dict[str, tuple[tuple[bool, bool, bool], str, str]] = {}
    with args.csv.open("rt", encoding="utf-8-sig", newline="") as inp:
        for row in csv.DictReader(inp):
            raw = (row["word"] or "").strip()
            word = raw.lower().replace("’", "'")
            if word not in words:
                continue
            zh = details(row["translation"] or "", True, MAX_ZH_CHARS, 5)
            en = details(row["definition"] or "", False, MAX_EN_CHARS, 3)
            if not (zh or en):
                continue
            ranking = (not (zh and en), raw != word, not zh)
            old = records.get(word)
            if old is None or ranking < old[0]:
                records[word] = (ranking, zh, en)

    if not records:
        parser.error("No suitable detail rows.")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    uncompressed = 0
    with args.output.open("wb") as dst, gzip.GzipFile(filename="", mode="wb",
            compresslevel=9, mtime=0, fileobj=dst) as gz:
        for word, (_, zh, en) in sorted(records.items()):
            assert not any(c in zh + en for c in "\t\r\n")
            line = f"{word}\t{zh}\t{en}\n".encode("utf-8")
            gz.write(line)
            uncompressed += len(line)

    print(f"{len(records):,} detail rows; {sum(bool(r[1]) for r in records.values()):,} Chinese, "
          f"{sum(bool(r[2]) for r in records.values()):,} English")
    print(f"{args.output.stat().st_size:,} gzip bytes; {uncompressed:,} UTF-8 bytes")


if __name__ == "__main__":
    main()
