#!/usr/bin/env python3
"""Build a compact English -> Chinese TSV gzip asset from ECDICT official CSV.

Get the pinned source:
curl -fL https://raw.githubusercontent.com/skywind3000/ECDICT/39cfb9672c0906b63569e0453c2e6abfb9ab182a/ecdict.csv -o ecdict.csv
python3 tools/build_offline_dictionary.py ecdict.csv assets/offline_words.tsv.gz

The generator ships separately from the MIT-licensed dictionary data. See
assets/ECDICT-LICENSE.txt for the copyright notice and source details.
"""

from __future__ import annotations

import argparse
import csv
import gzip
import hashlib
import re
import unicodedata
from pathlib import Path


REVISION = "39cfb9672c0906b63569e0453c2e6abfb9ab182a"
PINNED_CSV_SHA256 = "d1ecbdf9ee2b920afb6f430ca6b6bb9f559588cf0dff86e04bd255f9390843cc"
WORD_RE = re.compile(r"[a-z]+(?:['-][a-z]+)*\Z")
CHINESE_RE = re.compile(r"[\u3400-\u9fff]")
NEW_LINES = re.compile(r"\\r\\n|\\n|\\r|[\r\n\u2028\u2029]+")
POS_RE = re.compile(r"^((?:n|v|vi|vt|a|ad|adj|adv|prep|pron|conj|interj|int|aux|num|abbr|pl)\.\s*|\[[^\]]{1,16}\]\s*)", re.I)
INFREQUENT = 9_999_999
REQUIRED = frozenset(("creep", "segregation", "precipitate", "recrystallization", "fracture",
                      "alloy", "irradiation", "ductility", "resilient"))
ACADEMIC = REQUIRED | frozenset("""
    anneal annealing anisotropic anisotropy austenite deformation dislocation diffusivity
    dispersion dispersoid dissolution eutectic fatigue ferrite embrittlement extensometer
    fractography intergranular intragranular transgranular recrystallisation grain crystallographic
    homogenization indentation microhardness microstructure microalloying metallography
    molybdenum zirconium niobium rhenium tungsten tantalum titanium hafnium uranium
    recrystallize nucleation coarsening precipitated precipitation phase martensite irradiation
    vacancy swelling intragranular oxidation corrosion oxide carbide nitriding passivation
    porosity precipitate hardness ductile brittleness brittle elongation plasticity stiffness
    modulus strain triaxiality viscoplasticity nanoindentation tensile torsion fracture fracturing
    shear tensile delamination crack toughness fracture creep creep-fatigue lamella lamellar
    quench sinter sintering densification extrusion swaging texture twinning equiaxed
    austenitization hypoeutectic hypereutectic bainite pearlite nitride phase-field
    recrystallized matrix constituent spectroscopy diffraction thermal thermomechanical
    epitaxial metastable irradiated ion-induced work-hardening
""".split())
# Compact usage annotations authored for this adaptation, not upstream examples.
EDITORIAL = {
    "creep": "n. 蠕变（恒定载荷或应力下随时间累积的变形）；vi. 爬行、蔓延",
    "ductility": "n. 延性（材料断裂前发生塑性变形的能力）、延展性",
    "fracture": "n. 断裂、骨折；v. 使破裂、断开",
    "irradiation": "n. 辐照、照射",
    "precipitate": "n. 析出物、沉淀物；v. 析出、使沉淀、促使；adj. 仓促的",
    "recrystallisation": "n. 再结晶（英式拼写）",
    "recrystallization": "n. 再结晶（形变组织中新晶粒形成和长大的过程）",
    "resilient": "adj. 有弹性的、能恢复的、适应力强的",
    "segregation": "n. 偏析（成分在局部富集或贫化）、分隔、隔离",
}


def numeric(s: str | None) -> int:
    return int(s) if s and s.isdigit() and len(s) < 8 else 0


def plain(s: str) -> str:
    # Keep IPA codepoints intact. Only normalize whitespace/control separators.
    return " ".join("".join(" " if unicodedata.category(c).startswith("C") else c
                            for c in s).split())


def glosses(value: str) -> str:
    segments: list[str] = []
    for line in NEW_LINES.split(value):
        line = plain(line)
        if not CHINESE_RE.search(line):
            continue
        pos = POS_RE.match(line)
        body = line[pos.end():] if pos else line
        head = pos[1].strip() + " " if pos else ""
        # Split sense lists only outside brackets/parentheses.
        inside = 0
        start = 0
        parts: list[str] = []
        for i, c in enumerate(body):
            if c in "(（[【":
                inside += 1
            if c in ")）]】":
                inside = max(inside - 1, 0)
            if inside == 0 and c in ",，;；、":
                parts.append(body[start:i].strip())
                start = i + 1
        parts.append(body[start:].strip())
        unique = list(dict.fromkeys(x for x in parts if x))
        segment = head + "、".join(unique[:3])
        if segment not in segments:
            segments.append(segment)
        if len(segments) >= 3:
            break
    return "；".join(segments)[:105].rstrip("；、 ")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--limit", type=int, default=35_000, choices=range(100, 35_001), metavar="100..35000")
    parser.add_argument("--allow-other-revision", action="store_true")
    args = parser.parse_args()
    digest_file = hashlib.sha256()
    with args.csv.open("rb") as raw:
        for chunk in iter(lambda: raw.read(1 << 20), b""):
            digest_file.update(chunk)
    digest = digest_file.hexdigest()
    if digest != PINNED_CSV_SHA256 and not args.allow_other_revision:
        parser.error(f"Unexpected corpus SHA-256 {digest}; expected {PINNED_CSV_SHA256} at {REVISION}.")

    entries: dict[str, tuple[tuple[int, ...], str, str]] = {}
    with args.csv.open("rt", encoding="utf-8-sig", newline="") as source:
        for row in csv.DictReader(source):
            raw = (row["word"] or "").strip()
            word = raw.lower().replace("’", "'")
            if not 1 <= len(word) <= 42 or not WORD_RE.fullmatch(word):
                continue

            frq = numeric(row["frq"]) or INFREQUENT
            bnc = numeric(row["bnc"]) or INFREQUENT
            tagged = bool((row["tag"] or "").strip())
            frequent = min(frq, bnc)
            force = word in ACADEMIC
            if not force and frequent == INFREQUENT and not tagged:
                continue

            ipa = plain(row["phonetic"] or "")[:90]
            zh = EDITORIAL.get(word) or glosses(row["translation"] or "")
            if not CHINESE_RE.search(zh):
                continue
            score = (not force, frequent, max(frq, bnc), not tagged, raw != word, not ipa)
            old = entries.get(word)
            if old is None or score < old[0]:
                entries[word] = (score, ipa, zh)

    selected = sorted(sorted(entries, key=lambda word: (entries[word][0], word))[:args.limit])
    missing = REQUIRED.difference(selected)
    if missing:
        parser.error("Required headwords absent: " + ", ".join(sorted(missing)))

    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("wb") as out, gzip.GzipFile(filename="", mode="wb", fileobj=out,
                                                      compresslevel=9, mtime=0) as archive:
        for word in selected:
            _, ipa, zh = entries[word]
            assert "\t" not in ipa + zh and "\n" not in ipa + zh
            archive.write(f"{word}\t{ipa}\t{zh}\n".encode("utf-8"))
    print(f"{len(selected):,} words, {sum(bool(entries[k][1]) for k in selected):,} with phonetics")
    print(f"{args.output.stat().st_size:,} compressed bytes; {sum(k in ACADEMIC for k in selected)} academic-priority")
    for k in sorted(REQUIRED):
        print(k, *entries[k][1:], sep="\t")


if __name__ == "__main__":
    main()
