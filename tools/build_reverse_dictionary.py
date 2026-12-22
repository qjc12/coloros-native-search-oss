#!/usr/bin/env python3
"""Build the local Chinese -> English lookup index with exact Chinese keys.

Run from the project root:
  python3 tools/build_reverse_dictionary.py assets/offline_words.tsv.gz \
    assets/reverse_words.tsv.gz --ecdict-csv /path/to/pinned/ecdict.csv

The optional CSV is used only to rank ambiguous matches with its frequency
columns; the index retains no frequencies. Use the pinned official corpus
listed in assets/ECDICT-LICENSE.txt. Glosses come from the bundled forward
dictionary, with a small set of editorial priorities below. This is not a
sentence translator: keys are whole Chinese senses, never arbitrary substrings,
and results are at most three single English headwords in the forward index.
"""

from __future__ import annotations

import argparse
import csv
import gzip
import hashlib
import re
import unicodedata
from collections import defaultdict
from pathlib import Path

PINNED_CSV = "d1ecbdf9ee2b920afb6f430ca6b6bb9f559588cf0dff86e04bd255f9390843cc"
ENGLISH = re.compile(r"[a-z]+(?:['-][a-z]+)*\Z")
HAN_TERM = re.compile(r"[\u3400-\u9fff]{2,10}\Z")
HAN_SINGLE = re.compile(r"[\u3400-\u9fff]\Z")
POS = re.compile(r"^(?:(?:n|v|vi|vt|a|ad|adj|adv|prep|pron|conj|interj|int|aux|num|abbr|pl)\.\s*|\[[^\]]{1,16}\]\s*)", re.I)
TRAILING_NOTES = re.compile(r"^([\u3400-\u9fff]+)(?:\([^()]{1,48}\)|\[[^\[\]]{1,16}\])+$")
SPLIT_CHARS = frozenset("、,，;；\n\r")
OPENERS = "()（）[]【】"
NOT_RANKED = 9_999_999

# These starter mappings prefer the meaning useful in the search box.
# One-character keys are deliberate, not a side effect of parsing.
PRIORITY_DATA = """
蠕变 creep
再结晶 recrystallization recrystallisation
偏析 segregation
偏聚 segregation
钼 molybdenum
铼 rhenium
钨 tungsten
钛 titanium
锆 zirconium
铌 niobium
钽 tantalum
铪 hafnium
钒 vanadium
铀 uranium
铁 iron
铜 copper
铝 aluminium aluminum
镁 magnesium
锌 zinc
镍 nickel
铬 chromium
硅 silicon
硼 boron
碳 carbon
氧 oxygen
氮 nitrogen
氢 hydrogen
辐照 irradiation
照射 irradiation exposure
析出 precipitation precipitate
析出物 precipitate
析出相 precipitate
合金 alloy
材料 material
冶金 metallurgy
金相 metallography
断裂 fracture breakage
疲劳 fatigue
硬度 hardness
显微硬度 microhardness
延性 ductility
延展性 ductility malleability
脆性 brittleness
脆化 embrittlement
韧性 toughness
晶粒 grain
晶体 crystal
位错 dislocation
变形 deformation
塑性 plasticity
弹性 elasticity
有弹性的 resilient elastic
回弹 rebound
拉伸 tension stretching
应变 strain
应力 stress
温度 temperature
模量 modulus
密度 density
扩散 diffusion
热扩散率 diffusivity
氧化 oxidation
腐蚀 corrosion
氧化物 oxide
碳化物 carbide
氮化物 nitride
退火 annealing anneal
淬火 quenching quench
烧结 sintering sinter
时效 aging
锻造 forging forge
轧制 rolling
挤压 extrusion
硬化 hardening
基体 matrix
显微组织 microstructure
微观组织 microstructure
各向异性 anisotropy
各向同性 isotropy
马氏体 martensite
铁素体 ferrite
奥氏体 austenite
孪晶 twinning twin
织构 texture
空位 vacancy
孔隙率 porosity
扩散率 diffusivity
晶间 intergranular
穿晶 transgranular
热机械 thermomechanical
衍射 diffraction
吸附 adsorption
吸收 absorption
熔化 melting
凝固 solidification
形核 nucleation
偏振 polarization
弥散 dispersion
黏度 viscosity
脆化 embrittlement
装置 apparatus device
仪器 instrument
设备 equipment
样品 sample specimen
试样 specimen sample
样本 sample specimen
论文 paper thesis dissertation
综述 review survey
实验 experiment
文献 literature reference
参考文献 reference bibliography
数据 data
结果 result
计算 calculation calculate
模拟 simulation simulate
模型 model
方法 method
统计 statistics
分析 analysis analyze
误差 error
不确定度 uncertainty
精度 precision accuracy
校准 calibration
验证 verification validation
测试 test testing trial
测量 measurement measure
你好 hello hi
您好 hello
谢谢 thanks
感谢 thank
再见 goodbye
扶手 handrail armrest
栏杆 railing
登机 boarding embark
登船 boarding embark
车站 station
机场 airport
翻译 translate translation
词典 dictionary
字典 dictionary
释义 definition
发音 pronunciation
单词 word
句子 sentence
英语 English
搜索 search
浏览器 browser
网页 webpage
网站 website
网址 url
链接 link
打开 open
关闭 close
显示 display
设置 settings setting
应用 app application
文件 file
便签 note
截图 screenshot
剪贴板 clipboard
键盘 keyboard
屏幕 screen
电池 battery
温度 temperature
网络 network
下载 download
安装 install installation
保存 save
撤消 undo
复制 copy
粘贴 paste
清空 clear
排序 sort
语言 language
颜色 color colour
相 phase
光 light
力 force
热 heat
"""


def numeric(value: str | None) -> int:
    return int(value) if value and value.isdigit() and len(value) < 8 and int(value) > 0 else NOT_RANKED


def read_ranks(path: Path | None, words: set[str]) -> dict[str, int]:
    if path is None:
        return {}
    expected = hashlib.sha256()
    with path.open("rb") as incoming:
        for data in iter(lambda: incoming.read(1 << 20), b""):
            expected.update(data)
    if expected.hexdigest() != PINNED_CSV:
        raise ValueError("ECDICT CSV does not match the pinned revision.")
    ranks = {}
    with path.open("rt", encoding="utf-8-sig", newline="") as incoming:
        for row in csv.DictReader(incoming):
            word = (row["word"] or "").strip().lower().replace("’", "'")
            if word not in words:
                continue
            rank = min(numeric(row.get("frq")), numeric(row.get("bnc")))
            ranks[word] = min(rank, ranks.get(word, NOT_RANKED))
    return ranks


def clean_sense(raw: str) -> str | None:
    piece = unicodedata.normalize("NFKC", raw).strip(" .。!！?？:：…")
    while True:
        reduced = POS.sub("", piece, count=1).strip()
        if reduced == piece:
            break
        piece = reduced
    notes = TRAILING_NOTES.fullmatch(piece)
    if notes:
        piece = notes[1]
    return piece if HAN_TERM.fullmatch(piece) else None


def senses(gloss: str):
    previous = 0
    depth = 0
    for i, ch in enumerate(gloss):
        if ch in OPENERS[::2]:
            depth += 1
        elif ch in OPENERS[1::2]:
            depth = max(0, depth - 1)
        if depth == 0 and ch in SPLIT_CHARS:
            piece = clean_sense(gloss[previous:i])
            if piece:
                yield piece
            previous = i + 1
    piece = clean_sense(gloss[previous:])
    if piece:
        yield piece


def load_forward(path: Path) -> dict[str, str]:
    rows = {}
    with gzip.open(path, "rt", encoding="utf-8", newline="") as stream:
        for ln in stream:
            word, _, gloss = ln.rstrip("\r\n").split("\t")
            if not ENGLISH.fullmatch(word) or word in rows or not gloss:
                raise ValueError("Invalid or duplicate forward entry " + word)
            rows[word] = gloss
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("forward", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--ecdict-csv", type=Path)
    args = parser.parse_args()

    forward = load_forward(args.forward)
    ranks = read_ranks(args.ecdict_csv, set(forward))
    from_gloss: dict[str, set[str]] = defaultdict(set)
    for word, zh in forward.items():
        for piece in senses(zh):
            from_gloss[piece].add(word)

    curated: dict[str, list[str]] = defaultdict(list)
    missing: dict[str, list[str]] = defaultdict(list)
    for line in PRIORITY_DATA.strip().splitlines():
        key, *options = line.split()
        if not (HAN_TERM.fullmatch(key) or HAN_SINGLE.fullmatch(key)):
            raise ValueError("Invalid curated term " + key)
        for option in options:
            word = option.lower()
            if word not in forward:
                missing[key].append(word)
            elif word not in curated[key]:
                curated[key].append(word)

    args.output.parent.mkdir(parents=True, exist_ok=True)
    size = 0
    count = 0
    with args.output.open("wb") as file, gzip.GzipFile(filename="", mode="wb",
            fileobj=file, compresslevel=9, mtime=0) as archive:
        for term in sorted(from_gloss.keys() | curated.keys()):
            picked = list(curated.get(term, []))
            # Known starter phrases use reviewed options only, avoiding unrelated
            # frequency-ranked fallbacks when the Chinese phrase has a clear meaning.
            if not picked:
                choices = from_gloss.get(term, set())
                picked = sorted(choices, key=lambda word: (ranks.get(word, NOT_RANKED), len(word), word))
            if picked:
                wire = ("\t".join([term, *picked[:3]]) + "\n").encode("utf-8")
                archive.write(wire)
                size += len(wire)
                count += 1
    compressed = args.output.stat().st_size
    if compressed >= 1_300_000:
        raise ValueError(f"Reverse index exceeds 1.3 MB budget: {compressed:,}")
    keys_absent = len(set(missing) - curated.keys())
    print(f"{count:,} exact Chinese keys; {compressed:,} gzip bytes; {size:,} UTF-8 bytes")
    print(f"{len(curated)} editorial keys; {keys_absent} unmatched editable priorities skipped")


if __name__ == "__main__":
    main()
