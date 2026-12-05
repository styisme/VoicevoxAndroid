#!/usr/bin/env bash
# 重新拉取 App 依赖的三份二进制资产：Open JTalk 词典、.vvm 音源、voicevox_onnxruntime。
# 用法：tools/fetch-assets.sh            # 全部拉取
# 版本可覆盖：VVM_VERSION=0.17.1 ORT_VERSION=1.17.3 tools/fetch-assets.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MAIN="$ROOT/app/src/main"
TMP="$(mktemp -d)"
VVM_VERSION="${VVM_VERSION:-0.17.1}"
ORT_VERSION="${ORT_VERSION:-1.17.3}"
# 0.vvm 内含 4 个角色 10 个 style；需要更多就加：VVM_FILES="0.vvm 3.vvm"
VVM_FILES="${VVM_FILES:-0.vvm s0.vvm}"

echo "==> Open JTalk 词典"
curl -sSL -o "$TMP/dic.tar.gz" \
  https://github.com/r9y9/open_jtalk/releases/download/v1.11.1/open_jtalk_dic_utf_8-1.11.tar.gz
rm -rf "$MAIN/assets/dict"
mkdir -p "$MAIN/assets/dict"
tar xzf "$TMP/dic.tar.gz" -C "$MAIN/assets/dict" --strip-components=1

echo "==> 音源 $VVM_FILES (v$VVM_VERSION)"
mkdir -p "$MAIN/assets/models" "$MAIN/assets/licenses"
for f in $VVM_FILES; do
  curl -sSL -o "$MAIN/assets/models/$f" \
    "https://github.com/VOICEVOX/voicevox_vvm/releases/download/$VVM_VERSION/$f"
done
curl -sSL -o "$MAIN/assets/licenses/voicevox_vvm_TERMS.txt" \
  "https://github.com/VOICEVOX/voicevox_vvm/releases/download/$VVM_VERSION/TERMS.txt"

echo "==> voicevox_onnxruntime $ORT_VERSION (android)"
for pair in "arm64:arm64-v8a" "x64:x86_64"; do
  src="${pair%%:*}"; dst="${pair##*:}"
  curl -sSL -o "$TMP/ort-$src.tgz" \
    "https://github.com/VOICEVOX/onnxruntime-builder/releases/download/voicevox_onnxruntime-$ORT_VERSION/voicevox_onnxruntime-android-$src-$ORT_VERSION.tgz"
  mkdir -p "$MAIN/jniLibs/$dst"
  tar xzf "$TMP/ort-$src.tgz" -C "$TMP"
  cp "$TMP/voicevox_onnxruntime-android-$src-$ORT_VERSION/lib/libvoicevox_onnxruntime.so" \
     "$MAIN/jniLibs/$dst/"
done
cp "$TMP/voicevox_onnxruntime-android-arm64-$ORT_VERSION/TERMS.txt" \
   "$MAIN/assets/licenses/voicevox_onnxruntime_TERMS.txt"

echo "==> 完成"
du -sh "$MAIN/assets" "$MAIN/jniLibs"
rm -rf "$TMP"