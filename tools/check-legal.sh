#!/usr/bin/env bash
# 合法性自检：确认打出来的 APK 里该有的许可文件都在。
#
# 用法：tools/check-legal.sh <apk>
# CI 在打包后必跑这一步；本地发版前也建议跑一遍。
#
# 为什么要有这个脚本：本项目代码是 MIT，但包里同时塞了 VOICEVOX 的音源、
# VOICEVOX 自建的 onnxruntime 和 Open JTalk 词典，三者都不是 MIT。
# 少了条款原文，分发就属于「未履行署名/条款义务」，所以缺文件直接失败。
set -euo pipefail

APK="${1:?usage: tools/check-legal.sh <apk>}"
[ -f "$APK" ] || { echo "APK not found: $APK" >&2; exit 1; }

UNZIP="$(command -v unzip || true)"
[ -n "$UNZIP" ] || { echo "unzip not found" >&2; exit 1; }

LIST="$("$UNZIP" -Z1 "$APK")"

required=(
  "assets/licenses/voicevox_vvm_TERMS.txt"          # 音源条款（允许随 App 再分发的前提）
  "assets/licenses/ZUNKO-VOICE-TERMS.txt"           # ずん子系音源本体条款（vvm 条款只链接到它）
  "assets/licenses/voicevox_onnxruntime_TERMS.txt"  # VOICEVOX 自建 onnxruntime 条款
  "assets/dict/COPYING"                             # Open JTalk 词典：修改 BSD
  "assets/models/0.vvm"                             # 音源本体（缺失说明资产没拉全）
  "assets/legal/LICENSE-MIT.txt"                    # 自研代码的 MIT（App 内许可页要显示）
  "assets/legal/LICENSE-SCOPE.md"                   # 哪些受 MIT、哪些不受
  "assets/legal/THIRD-PARTY-NOTICES.md"             # 第三方组件清单
  "assets/legal/licenses/JUMP3R-LGPL-2.1.txt"       # MP3 编码器 jump3r 的 LGPL-2.1 全文（LGPL 要求随二进制提供）
)

missing=0
for f in "${required[@]}"; do
  if ! grep -qx "$f" <<<"$LIST"; then
    echo "::error file=$APK::缺少 $f" >&2
    missing=1
  fi
done

# 每个**包内实际存在的** ABI 都要有 core 与 onnxruntime 两份 .so
# （splits 之后每个包只带自己的 ABI，不能强求两个 ABI 都在）
abis="$(sed -n 's#^lib/\([^/]*\)/.*#\1#p' <<<"$LIST" | sort -u)"
if [ -z "$abis" ]; then
  echo "::error file=$APK::包里没有任何 native 库" >&2
  missing=1
fi
for abi in $abis; do
  for so in libvoicevox_core_java_api.so libvoicevox_onnxruntime.so; do
    if ! grep -q "lib/$abi/$so" <<<"$LIST"; then
      echo "::error file=$APK::缺少 lib/$abi/$so" >&2
      missing=1
    fi
  done
done

if [ "$missing" -ne 0 ]; then
  echo "许可/资产自检失败，拒绝发布这个包。" >&2
  exit 1
fi

# 许可页是按固定路径读的，路径和代码里的 docs 列表必须一致，否则用户看到的是空白
if ! grep -q "assets/legal/THIRD-PARTY-NOTICES.md" <<<"$LIST"; then
  echo "::error file=$APK::许可页依赖的 legal/ 目录没进包（检查 app/build.gradle.kts 的 copyLegalDocs）" >&2
  exit 1
fi

echo "许可自检通过：条款原文、词典 COPYING、音源、应用内许可文档、native 库齐全。"
