#!/usr/bin/env python3
"""重生成 ZH→JA 的内置读音表（带声调）。

产物是 `app/src/main/assets/zh/chars.tsv` 与 `phrases.tsv`，格式不变：
`汉字<TAB>拼音` / `词组<TAB>空格分隔的拼音`。唯一区别是拼音尾部带 1–4 的声调数字
（`ma1` / `yin2` / `hao3` / `ma4`），轻声不带数字。`ZhJa` 读表时把数字拆出来，
音段照旧走 cn2kana 的声韵母表，声调交给 `ZhTone` 的韵律模型。

为什么要有声调：2026-12-10 的桌面实测（tools/ 外的临时探针）表明，只有把四声写成
mora 音高目标，日语音库读中文才不是「一平到底的日语腔」；而声调信息在旧表里
（`ma` 而不是 `ma1`）已经被丢掉了。

用法：
    python3 tools/gen-zh-assets.py            # 覆盖两个 tsv
    python3 tools/gen-zh-assets.py --check    # 只统计，不写盘

依赖 pypinyin（生成用，运行时不需要）。VM 上的版本是 0.55.0，与表头注释一致。
"""

import argparse
import io
import os
import re
import sys

from pypinyin import Style, pinyin

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets", "zh")

# 拼音只允许这一种形状：小写字母 + 可选声调数字
PINYIN_OK = re.compile(r"^[a-z]+[1-5]?$")


def read_tsv(path):
    rows = []
    for line in io.open(path, encoding="utf-8").read().split("\n"):
        if not line.strip():
            continue
        key, value = line.split("\t", 1)
        rows.append((key, value))
    return rows


def toned(reading):
    """pypinyin 的 TONE3 结果已经是 `ma1` 这种形状，这里只做一次格式校验。"""
    text = reading.strip()
    return text if PINYIN_OK.match(text) else None


def read_char(ch):
    got = pinyin(ch, style=Style.TONE3, heteronym=False, errors=lambda x: [[None]])
    first = got[0][0] if got and got[0] else None
    return toned(first) if first else None


def read_phrase(word):
    got = pinyin(word, style=Style.TONE3, heteronym=False, errors=lambda x: [[None]])
    out = []
    for item in got:
        value = item[0] if item else None
        if not value:
            return None
        value = toned(value)
        if value is None:
            return None
        out.append(value)
    return " ".join(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true")
    args = ap.parse_args()

    chars_path = os.path.join(ASSETS, "chars.tsv")
    phrases_path = os.path.join(ASSETS, "phrases.tsv")

    chars, missed = [], 0
    for ch, _ in read_tsv(chars_path):
        reading = read_char(ch)
        if reading is None:
            reading = "?"
        if reading.endswith("?"):
            missed += 1
        chars.append((ch, reading))

    phrases, missing = [], 0
    for word, _ in read_tsv(phrases_path):
        reading = read_phrase(word)
        if reading is None:
            missing += 1
            continue
        phrases.append((word, reading))

    print("chars %d（无读音 %d）" % (len(chars), missed))
    print("phrases %d（丢弃 %d）" % (len(phrases), missing))
    if args.check:
        return 0

    io.open(chars_path, "w", encoding="utf-8", newline="\n").write(
        "\n".join("%s\t%s" % row for row in chars) + "\n"
    )
    io.open(phrases_path, "w", encoding="utf-8", newline="\n").write(
        "\n".join("%s\t%s" % row for row in phrases) + "\n"
    )
    print("written", chars_path, phrases_path)
    return 0


if __name__ == "__main__":
    sys.exit(main())
