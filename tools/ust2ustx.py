#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""UST → USTX 转换器（给 VoicevoxAndroid / OpenUtau 导入用）。

规则：
- 位置按每块 `Length` 累加（UST 音符是首尾相接的，空隙只能是 `Lyric=R` 的休止）；
- `Lyric=R` 的休止直接丢弃，位置照旧累加 —— 导入后空隙自动变成静音；
- `を` → `お`、`ゐ` → `い`、`ゑ` → `え`：歌唱时就这么读，而且 VOICEVOX 的乐谱不接受「ヲ」；
- `PBS/PBW/PBY` 弯音不转：UTAU 各家工具对纵轴量纲（半音 / 音分）并不统一，宁可留干净音高。

用法：
    python3 ust2ustx.py <out_dir> <file.ust> [file.ust ...]
    python3 ust2ustx.py <out_dir> --merge <name> <file.ust> [...]   # 合成一个多轨工程
"""

import os
import re
import sys


def parse_ust(path):
    raw = open(path, encoding="utf-8-sig", errors="replace").read().replace("\r\n", "\n")
    tempo = 120.0
    notes = []  # (position, length, tone, lyric)
    position = 0
    for block in re.split(r"\n(?=\[#)", raw.strip()):
        lines = [line for line in block.split("\n") if line.strip()]
        if not lines:
            continue
        head = lines[0].strip()
        fields = {}
        for line in lines[1:]:
            if "=" in line:
                key, value = line.split("=", 1)
                fields[key.strip()] = value.strip()
        if head.startswith("[#SETTING"):
            try:
                tempo = float(fields.get("Tempo", tempo))
            except ValueError:
                pass
            continue
        if not re.match(r"\[#\d+\]", head):
            continue
        length = int(round(float(fields.get("Length", "0") or 0)))
        tone = int(round(float(fields.get("NoteNum", "60") or 60)))
        lyric = fields.get("Lyric", "")
        lyric = lyric.replace("を", "お").replace("ゐ", "い").replace("ゑ", "え")
        if lyric not in ("R", "") and length > 0:
            notes.append((position, length, tone, lyric))
        position += length
    return tempo, notes, position


def build(name, tempo, tracks, resolution=480):
    """tracks: [(track_name, [(position, length, tone, lyric)])]

    写出的是 **OpenUtau 原版写盘格式**（snake_case 键名、列表项顶格），
    这样 OpenUtau 电脑版和 VoicevoxAndroid 0.22.1+ 都能直接读；0.22.0 只认旧的
    camelCase（ustxVersion / TrackName / voiceParts），那个格式 OpenUtau 是打不开的。
    """
    end = max([pos + length for _, notes in tracks for pos, length, _, _ in notes] + [resolution])
    out = [
        'ustx_version: "0.7"',
        'name: "%s"' % name,
        'comment: "Converted from .ust"',
        'output_dir: "Vocal"',
        'cache_dir: "UCache"',
        "resolution: %d" % resolution,
        "key: 0",
        "time_signatures:",
        "- bar_position: 0",
        "  beat_per_bar: 4",
        "  beat_unit: 4",
        "tempos:",
        "- position: 0",
        "  bpm: %s" % (int(tempo) if tempo % 1 == 0 else tempo),
        "tracks:",
    ]
    for track_name, _ in tracks:
        out.extend([
            '- singer: ""',
            '  phonemizer: ""',
            '  track_name: "%s"' % track_name,
            '  track_color: "Blue"',
            "  mute: false",
            "  solo: false",
            "  volume: 0",
            "  pan: 0",
        ])
    out.append("voice_parts:")
    for index, (track_name, notes) in enumerate(tracks):
        if not notes:
            continue
        out.extend([
            "- duration: %d" % end,
            "  position: 0",
            "  track_no: %d" % index,
            '  name: "%s"' % track_name,
            '  comment: ""',
            "  notes:",
        ])
        for position, length, tone, lyric in sorted(notes):
            out.extend([
                "  - position: %d" % position,
                "    duration: %d" % length,
                "    tone: %d" % tone,
                '    lyric: "%s"' % lyric.replace('"', '\\"'),
            ])
    return "\n".join(out) + "\n"


def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 1
    out_dir = argv[1]
    rest = argv[2:]
    merge = False
    merge_name = "merged"
    if rest and rest[0] == "--merge":
        merge = True
        merge_name = rest[1]
        rest = rest[2:]
    os.makedirs(out_dir, exist_ok=True)

    songs = []
    for path in rest:
        tempo, notes, total = parse_ust(path)
        label = os.path.splitext(os.path.basename(path))[0]
        songs.append((label, tempo, notes))
        seconds = total / 480.0 * 60.0 / tempo
        print("%-10s tempo=%s notes=%d total=%d ticks (%.1fs)" % (label, tempo, len(notes), total, seconds))
        if not merge:
            open(os.path.join(out_dir, label + ".ustx"), "w", encoding="utf-8").write(
                build(label, tempo, [(label, notes)]))

    if merge and songs:
        merged = build(merge_name, songs[0][1], [(label, notes) for label, _, notes in songs])
        target = os.path.join(out_dir, merge_name + ".ustx")
        open(target, "w", encoding="utf-8").write(merged)
        print("merged ->", target)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
