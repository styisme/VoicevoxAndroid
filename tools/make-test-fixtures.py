#!/usr/bin/env python3
"""生成回归测试用的合成 .ustx 样本（无第三方版权）。

为什么要有这个脚本：`samples/ustx/` 早期放的是真实歌曲转换出来的工程，含他人作品的旋律与歌词，
公开仓库时不能带。这里改成**程序生成的音阶/和弦**，覆盖同样的解析分支：
多 part、多轨、调音点、前导休止。

用法：python3 tools/make-test-fixtures.py
生成后 `app/src/test/java/.../UstxParseTest.kt` 里的数字必须与之一致。
"""
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "samples", "ustx")


def note(pos, dur, tone, lyric):
    return (
        f"      - position: {pos}\n"
        f"        duration: {dur}\n"
        f"        tone: {tone}\n"
        f'        lyric: "{lyric}"\n'
    )


def note_with_pitch(pos, dur, tone, lyric, points):
    text = note(pos, dur, tone, lyric)
    text += "        pitch:\n          data:\n"
    for x, y in points:
        text += f"            - {{x: {x}, y: {y}}}\n"
    text += "          snapFirst: true\n"
    return text


def header(resolution, bpm, name):
    return (
        "ustxVersion: 0.6\n"
        f'name: "{name}"\n'
        'comment: ""\n'
        'outputDir: "Vocal"\n'
        'cacheDir: "UCache"\n'
        f"resolution: {resolution}\n"
        "key: 0\n"
        "timeSignatures:\n"
        "  - barPosition: 0\n    beatPerBar: 4\n    beatUnit: 4\n"
        "tempos:\n"
        f"  - position: 0\n    bpm: {bpm}\n"
    )


def track(name, mute=False, solo=False, volume=0.0, pan=0.0):
    return (
        '  - singer: ""\n'
        '    phonemizer: ""\n'
        f'    TrackName: "{name}"\n'
        '    TrackColor: "Blue"\n'
        f"    Mute: {str(mute).lower()}\n"
        f"    Solo: {str(solo).lower()}\n"
        f"    Volume: {volume}\n"
        f"    Pan: {pan}\n"
    )


def part(position, duration, track_no, name, notes):
    return (
        f"  - position: {position}\n"
        f"    duration: {duration}\n"
        f"    trackNo: {track_no}\n"
        f'    name: "{name}"\n'
        '    comment: ""\n'
        "    notes:\n"
        + "".join(notes)
    )


def openutau_07():
    """**照抄 OpenUtau 原版写盘格式**的样本（snake_case + 列表项顶格 + 音符里的嵌套列表）。

    0.22.0 只认 C# 属性名（voiceParts / TrackName），而真正的 OpenUtau 工程是
    voice_parts / track_name / track_no / snap_first，于是导入必抛 `no note found in .ustx`。
    这个样本把三个坑都放进去了：
      1) 段名/键名 snake_case；
      2) `tracks`、`voice_parts` 的列表项**顶格**（0 格），音符 2 格；
      3) 音符里带 `phoneme_expressions` 这种以 `-` 开头的嵌套列表，且 track 里带
         `voice_color_names: - ""`（不能被当成新 track）。
    期望：2 轨、轨名「主旋律 / 和声」、7 + 2 个音符、调音点非空、音量 -6dB / 声像 -30。
    """
    def n(pos, tone, lyric, pitch=None):
        text = (
            f"  - position: {pos}\n"
            f"    duration: 240\n"
            f"    tone: {tone}\n"
            f"    lyric: {lyric}\n"
        )
        if pitch:
            text += "    pitch:\n      data:\n"
            for x, y in pitch:
                text += f"      - {{x: {x}, y: {y}, shape: io}}\n"
            text += "      snap_first: false\n"
        text += (
            "    vibrato: {length: 0, period: 175, depth: 25, in: 10, out: 10, shift: 0, drift: 0, vol_link: 0}\n"
            "    phoneme_expressions:\n"
            "    - {index: 0, abbr: mod, value: 0}\n"
            "    phoneme_overrides: []\n"
        )
        return text

    def track_real(name, volume=0, pan=0, mute=False, solo=False):
        return (
            "- singer: \u8db3\u7acb\u30ec\u30a4ver3.5.0\n"
            "  phonemizer: OpenUtau.Plugin.Builtin.JapanesePresampPhonemizer\n"
            "  renderer_settings:\n"
            "    renderer: WORLDLINE-R\n"
            f"  track_name: {name}\n"
            "  track_color: Blue\n"
            f"  mute: {str(mute).lower()}\n"
            f"  solo: {str(solo).lower()}\n"
            f"  volume: {volume}\n"
            f"  pan: {pan}\n"
            "  track_expressions: []\n"
            "  voice_color_names:\n"
            "  - \"\"\n"
        )

    def part_real(name, track_no, notes):
        # part 的列表项顶格（`- duration:`），字段缩进 2 格，音符 2 格起——和 OpenUtau 写盘一致
        return (
            "- duration: 1200\n"
            f"  name: {name}\n"
            '  comment: ""\n'
            f"  track_no: {track_no}\n"
            "  position: 0\n"
            "  notes:\n"
            + "".join(notes)
        )

    lead = [
        n(0, 70, "た", [(-138.3, 14.3), (0, -30), (91.5, 0)]),
        n(240, 72, "い"),
        n(480, 74, "う"),
        n(720, 76, "え"),
    ]
    harmony = [n(0, 62, "か"), n(240, 64, "き"), n(480, 65, "く")]
    bass = [n(0, 48, "さ"), n(240, 50, "し")]

    text = (
        'ustx_version: "0.7"\n'
        'name: "OpenUtau07"\n'
        'comment: ""\n'
        'output_dir: Vocal\n'
        'cache_dir: UCache\n'
        "resolution: 480\n"
        "key: 0\n"
        "time_signatures:\n"
        "- bar_position: 0\n"
        "  beat_per_bar: 4\n"
        "  beat_unit: 4\n"
        "tempos:\n"
        "- position: 0\n"
        "  bpm: 164\n"
        "tracks:\n"
        + track_real("主旋律")
        + track_real("和声", volume=-6.0, pan=-30.0)
        + "voice_parts:\n"
        + part_real("Lead", 0, lead)
        + part_real("Lead-B", 0, harmony)
        + part_real("Bass", 1, bass)
        + "wave_parts: []\n"
    )
    write("openutau-0.7.ustx", text)


def write(file_name, text):
    path = os.path.join(OUT, file_name)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    print("wrote", os.path.relpath(path, ROOT), len(text), "bytes")


def scale():
    """一个八度音阶：8 个音符，前导休止 480 tick。"""
    notes = [note(480 + i * 240, 240, 60 + i, "ら") for i in range(8)]
    text = header(480, 120.0, "Scale") + "tracks:\n" + track("Scale")
    text += "voiceParts:\n" + part(0, 2640, 0, "Scale", notes)
    write("scale.ustx", text)


def two_parts():
    """同一轨两个 part：回归「part 里的 notes 被当成新 part」的老 bug。"""
    # 音符 position 是**相对 part 起点**的，part B 从 1920 开始，音符写 0 / 240
    first = [note(i * 240, 240, 60 + i, "か") for i in range(3)]
    second = [note(i * 240, 240, 67 + i, "き") for i in range(2)]
    text = header(480, 96.0, "TwoParts") + "tracks:\n" + track("TwoParts")
    text += "voiceParts:\n"
    text += part(0, 720, 0, "A", first)
    text += part(1920, 480, 0, "B", second)
    write("two-parts.ustx", text)


def multi_track():
    """三条轨：6 + 4 + 3 = 13 个音符，名字取自 TrackName。"""
    lead = [note(i * 480, 480, 72 + i, "ら") for i in range(6)]
    harmony = [note(i * 480, 480, 64 + i, "り") for i in range(4)]
    bass = [note(i * 960, 960, 48 + i * 2, "る") for i in range(3)]
    text = header(480, 132.0, "MultiTrack")
    text += "tracks:\n" + track("Lead") + track("Harmony", volume=-6.0, pan=-30.0) + track("Bass", mute=True)
    text += "voiceParts:\n"
    text += part(0, 2880, 0, "Lead", lead)
    text += part(480, 1920, 1, "Harmony", harmony)
    text += part(0, 2880, 2, "Bass", bass)
    write("multi-track.ustx", text)


def pitch_edit():
    """带调音点的三个音符：验证 pitch.data → pitchEdit。"""
    notes = [
        note_with_pitch(0, 480, 60, "あ", [(0.0, 0.0), (120.0, -5.0), (240.0, 0.0)]),
        note_with_pitch(480, 480, 62, "い", [(0.0, 0.0), (240.0, 10.0)]),
        note_with_pitch(960, 480, 64, "う", [(0.0, 0.0)]),
    ]
    text = header(480, 120.0, "PitchEdit") + "tracks:\n" + track("Bend")
    text += "voiceParts:\n" + part(0, 1440, 0, "Bend", notes)
    write("pitch-edit.ustx", text)


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    scale()
    two_parts()
    multi_track()
    pitch_edit()
    openutau_07()
