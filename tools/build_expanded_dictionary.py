#!/usr/bin/env python3
"""Extend the regular pinned ECDICT assets without changing prior rows.

Create the baseline in a separate directory (never overwrite shipped expanded
assets with the baseline), using the pinned CSV from ECDICT-LICENSE.txt:
  python3 tools/build_offline_dictionary.py ecdict.csv baseline/offline_words.tsv.gz
  python3 tools/build_reverse_dictionary.py baseline/offline_words.tsv.gz baseline/reverse_words.tsv.gz --ecdict-csv ecdict.csv
  python3 tools/build_dictionary_details.py baseline/offline_words.tsv.gz ecdict.csv baseline/word_details.tsv.gz
  python3 tools/build_expanded_dictionary.py ecdict.csv baseline assets

Source terms favor corpus ranking. Additional original materials terms mark
the intended usage instead of copying inaccurate disability or medical
abbreviation senses. Existing rows and Chinese candidate ordering are
immutable. Newly added reverse keys match whole senses, not arbitrary
substrings. This package does not use CC-CEDICT or offer sentence translation.
"""
from __future__ import annotations
import argparse
import csv
import gzip
import hashlib
from collections import defaultdict
from pathlib import Path

import build_offline_dictionary as compact
import build_dictionary_details as full
import build_reverse_dictionary as reverse

NAMES = ("offline_words.tsv.gz", "reverse_words.tsv.gz", "word_details.tsv.gz")
EXPECTED = (35000, 59051, 35000)
MAX_TOTAL = 4_650_000
MAX_FORWARD = 56000
MAX_DETAIL_ADD = 6000
MAX_REV_ADD = 33_000

# Original concise glosses for specialist use; any available phonetic comes
# only from the pinned ECDICT source. Do not invent IPA for missing entries.
NOTES = """
microindentation|n. 显微压痕；显微压入试验|n. An indentation test made at the microscopic scale.
nanoindenter|n. 纳米压痕仪|n. An instrument for indentation at very small depths and forces.
micropillar|n. 微柱；微柱试样|n. A micrometre-scale pillar, often used in small-scale mechanical tests.
microalloyed|adj. 微合金化的
microalloying|n. 微合金化|n. The deliberate addition of small amounts of alloying elements to modify a material.
nanohardness|n. 纳米硬度
microhardness|n. 显微硬度
nanograin|n. 纳米晶粒
bimodal|adj. 双峰的
interdiffusion|n. 互扩散；相互扩散
self-diffusion|n. 自扩散|n. Atomic diffusion within a pure material without a net concentration gradient.
macrosegregation|n. 宏观偏析
microsegregation|n. 微观偏析
recrystallizing|v. 再结晶中；使再结晶
decarburization|n. 脱碳
recarburization|n. 再增碳
carbonitriding|n. 碳氮共渗
carburizing|n. 渗碳
quenching|n. 淬火；骤冷|n. Rapid cooling, especially as a heat-treatment step.
nanocrystalline|adj. 纳米晶的；由纳米晶粒构成的
nanostructured|adj. 纳米结构的
microvoid|n. 微孔洞；微空洞
microcrack|n. 微裂纹；显微裂纹
microporosity|n. 微孔隙率；显微疏松
nonstoichiometric|adj. 非化学计量的
isostructural|adj. 同结构的
intermetallics|n. 金属间化合物（复数）
amorphization|n. 非晶化
sinterability|n. 烧结性
subgrain|n. 亚晶；亚晶粒|n. A region within a crystal separated from adjacent regions by low-angle boundaries.
electropolishing|n. 电解抛光
metallographic|adj. 金相的
hardenability|n. 淬透性|n. The ability of a steel to develop hardness to a given depth during quenching.
weldability|n. 焊接性
castability|n. 铸造性
transpassivity|n. 过钝化
repassivation|n. 再钝化；重复钝化
depassivation|n. 去钝化；钝化膜失效
nanoprecipitate|n. 纳米析出物
overaging|n. 过时效
overageing|n. 过时效（英式拼写）
underaging|n. 欠时效
athermal|adj. 非热的；不依赖热激活的
isothermal|adj. 等温的；n. 等温线
workhardening|n. 加工硬化；形变硬化
solutionize|v. 进行固溶处理
solutionized|adj. 经固溶处理的
sensitization|n. 敏化
desensitization|n. 脱敏
thermocouple|n. 热电偶
calorimetry|n. 量热法
dilatometry|n. 膨胀测量法
dilatometer|n. 膨胀仪
nanoindent|v. 进行纳米压入
dpa|abbr. 每原子平均位移次数|abbr. Displacements per atom, a measure of accumulated radiation damage.
bcc|abbr. 体心立方（材料）|abbr. Body-centred cubic crystal structure.
fcc|abbr. 面心立方（材料）|abbr. Face-centred cubic crystal structure.
hcp|abbr. 密排六方（材料）|abbr. Hexagonal close-packed crystal structure.
ebsd|abbr. 电子背散射衍射|abbr. Electron backscatter diffraction.
tem|abbr. 透射电子显微术；透射电子显微镜|abbr. Transmission electron microscopy or microscope.
sem|abbr. 扫描电子显微术；扫描电子显微镜|abbr. Scanning electron microscopy or microscope.
xrd|abbr. X射线衍射|abbr. X-ray diffraction.
eds|abbr. 能量色散X射线谱|abbr. Energy-dispersive X-ray spectroscopy.
tma|abbr. 热机械分析|abbr. Thermomechanical analysis.
""".strip()
EXTRA_REV = """
微柱 micropillar
微合金化 microalloying
纳米压痕仪 nanoindenter
亚晶 subgrain
微观偏析 microsegregation
宏观偏析 macrosegregation
非晶化 amorphization
淬透性 hardenability
电解抛光 electropolishing
热机械分析 tma
电子背散射衍射 ebsd
扫描电子显微镜 sem
透射电子显微镜 tem
体心立方 bcc
面心立方 fcc
密排六方 hcp
""".strip()


def pinned(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest() == compact.PINNED_CSV_SHA256


def load(path):
    with gzip.open(path, "rt", encoding="utf-8", newline="") as f:
        rows = {}
        for row in f:
            key, rest = row.rstrip("\n").split("\t", 1)
            if key in rows:
                raise ValueError("Duplicate baseline key")
            rows[key] = rest
        return rows


def store(path, rows):
    with path.open("wb") as raw, gzip.GzipFile(filename="", fileobj=raw,
            mode="wb", compresslevel=9, mtime=0) as out:
        for k, v in sorted(rows.items()):
            assert "\n" not in k + v and "\r" not in k + v
            out.write(f"{k}\t{v}\n".encode("utf-8"))


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("csv", type=Path)
    args.add_argument("baseline", type=Path)
    args.add_argument("output", type=Path)
    opts = args.parse_args()
    if not pinned(opts.csv):
        args.error("Use the original pinned regular ECDICT CSV.")
    old_forward, old_reverse, old_detail = [load(opts.baseline / name) for name in NAMES]
    if tuple(map(len, (old_forward, old_reverse, old_detail))) != EXPECTED:
        args.error("Baseline counts do not match. Rebuild baseline separately using the three existing tools.")

    notes = {}
    for row in NOTES.splitlines():
        key, zh, *en = row.split("|")
        if key not in old_forward:
            notes[key] = (zh, en[0] if en else "")
    selected = {}
    with opts.csv.open(encoding="utf-8-sig", newline="") as source:
        for row in csv.DictReader(source):
            raw = row["word"].strip()
            word = raw.lower().replace("’", "'")
            if not 1 <= len(word) <= 42 or not compact.WORD_RE.fullmatch(word) or word in old_forward:
                continue
            frq = compact.numeric(row["frq"]) or compact.INFREQUENT
            bnc = compact.numeric(row["bnc"]) or compact.INFREQUENT
            if word not in notes and min(frq, bnc) == compact.INFREQUENT:
                continue
            zh = notes[word][0] if word in notes else compact.glosses(row["translation"] or "")
            if not compact.CHINESE_RE.search(zh):
                continue
            ipa = compact.plain(row["phonetic"] or "")[:90]
            rank = (word not in notes, min(frq, bnc), max(frq, bnc), raw != word, not ipa)
            chosen = selected.get(word)
            if chosen is None or rank < chosen[0]:
                selected[word] = (rank, ipa, zh, row["translation"] or "", row["definition"] or "")
    for word, (zh, en) in notes.items():
        if word not in selected:
            selected[word] = ((False, compact.INFREQUENT, compact.INFREQUENT, False, True), "", zh, zh, en)

    extra_all = sorted(selected, key=lambda word: (selected[word][0], word))
    limit = MAX_FORWARD - len(old_forward)
    extra = extra_all[:limit]
    merged_forward = dict(old_forward)
    merged_reverse = dict(old_reverse)
    merged_detail = dict(old_detail)
    new_rev = defaultdict(list)
    for word in extra:
        _, ipa, zh, raw_zh, raw_en = selected[word]
        merged_forward[word] = ipa + "\t" + zh
        for term in reverse.senses(zh):
            if term not in old_reverse and word not in new_rev[term]:
                new_rev[term].append(word)
        if len(merged_detail) < len(old_detail) + MAX_DETAIL_ADD:
            if word in notes:
                detail_zh, detail_en = notes[word]
                if not detail_en:
                    detail_en = full.details(raw_en, False, 155, 2)
            else:
                detail_zh = full.details(raw_zh, True, 165, 3)
                detail_en = full.details(raw_en, False, 165, 2)
            if detail_zh or detail_en:
                merged_detail[word] = detail_zh + "\t" + detail_en

    for line in EXTRA_REV.splitlines():
        term, word = line.split()
        if term not in old_reverse and word in merged_forward:
            new_rev[term] = [word]
    # Prefer two-to-five-character keys (natural single-word lookups) if capped.
    ordered_reverse = sorted(new_rev, key=lambda k: (len(k) > 5, len(k), k))
    for term in ordered_reverse[:MAX_REV_ADD]:
        merged_reverse[term] = "\t".join(new_rev[term][:3])
    assert len(merged_forward) <= 65_000
    assert len(merged_reverse) <= 125_000
    assert len(merged_detail) <= 50_000
    opts.output.mkdir(parents=True, exist_ok=True)
    for name, before, after in zip(NAMES, (old_forward, old_reverse, old_detail),
                                    (merged_forward, merged_reverse, merged_detail)):
        assert all(after[k] == v for k, v in before.items())
        store(opts.output / name, after)
        print(name, len(before), "→", len(after), "rows;", (opts.output / name).stat().st_size, "gzip bytes")
    total = sum((opts.output / name).stat().st_size for name in NAMES)
    if total > MAX_TOTAL:
        raise SystemExit(f"Budget exceeded: {total:,} > {MAX_TOTAL:,}. Reduce counts.")
    print(f"Total {total:,} compressed bytes; {len(notes)} added original specialist glosses.")


if __name__ == "__main__":
    main()
