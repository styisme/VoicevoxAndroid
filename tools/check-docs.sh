#!/usr/bin/env bash
# 文档五语齐备性自检：每个文档必须有 中文(.md) / 繁體中文(.zh-TW.md) / English(.en.md) /
# 日本語(.ja.md) / 한국어(.ko.md) 五份，每份顶部都要有交叉链接的切换行（链到其余四种）；
# 日文版不得残留简体中文用词（切换行本身除外）。
# 用法：bash tools/check-docs.sh   （在仓库根执行；CI 里的 "Check docs languages" 步骤也调用它）
set -uo pipefail

DOC_BASES=(
  "README"
  "CHANGELOG"
  "CONTRIBUTING"
  "LICENSE-SCOPE"
  "THIRD-PARTY-NOTICES"
  "docs/API"
  "AI_DISCLOSURE"
  "docs/AI-DEVELOPMENT-GUIDELINES"
  "docs/DEVELOPMENT-CONSTRAINTS"
)

# 只在中文里出现、日文里不该出现的词（多字词，避免与日文常用汉字误伤）。
# 切换行本身含「简体中文」，检查时会先剔除。
ZH_ONLY=(
  "简体中文" "设置" "页面" "声库" "数据" "网络" "时间轴" "缓存" "渲染" "导出" "导入"
  "轨道" "声线" "面板" "参数" "麦克风" "视频" "音频" "服务器" "客户端" "编译"
  "仓库" "文档" "下载" "上传" "安装" "支持" "我们" "你的" "可以" "已经"
  "如果" "因为" "所以" "但是" "这个" "那个" "什么" "怎么" "没有" "就是"
)

fail=0
note() { printf '  \033[31m✗\033[0m %s\n' "$1"; fail=$((fail + 1)); }
pass() { printf '  \033[32m✓\033[0m %s\n' "$1"; }

# 取文件前 8 行里的切换行（切换行必须紧跟标题，纵深不超过 3 行）
switch_line() { head -8 "$1" | grep -m1 -E '简体中文|繁體中文|日本語|English|한국어' || true; }

for base in "${DOC_BASES[@]}"; do
  echo "[$base]"
  before=$fail

  # 语言标签 → 文件后缀
  langs=(zh tw en ja ko)
  suffixes=(.md .zh-TW.md .en.md .ja.md .ko.md)
  files=()
  for i in "${!langs[@]}"; do
    files+=("${base}${suffixes[$i]}")
  done

  missing=0
  for f in "${files[@]}"; do
    if [ ! -f "$f" ]; then note "缺少 $f"; missing=1; fi
  done
  [ "$missing" -eq 0 ] || continue

  # 每个文件都必须链到另外四份
  for i in "${!files[@]}"; do
    f="${files[$i]}"
    line=$(switch_line "$f")
    if [ -z "$line" ]; then
      note "$f 顶部缺少语言切换行"
      continue
    fi
    for j in "${!files[@]}"; do
      [ "$i" -eq "$j" ] && continue
      other=$(basename "${files[$j]}")
      printf '%s' "$line" | grep -qF "($other)" || note "$f 的切换行没有链到 $other"
    done
  done

  # 日文版中文残留（剔除切换行后扫描）
  ja="${base}.ja.md"
  body=$(grep -v -F "$(switch_line "$ja")" "$ja" 2>/dev/null || true)
  for w in "${ZH_ONLY[@]}"; do
    if printf '%s' "$body" | grep -qF "$w"; then
      line_no=$(printf '%s\n' "$body" | grep -nF "$w" | head -1 | cut -d: -f1)
      note "$ja 残留中文用词「$w」（剔除切换行后第 ${line_no} 行）"
    fi
  done

  [ "$fail" -eq "$before" ] && pass "五语齐备且切换行互链"
done

# LICENSE 是法务文本：英文原文为唯一有效版本，另附中/日参考译本
echo "[LICENSE]"
for f in LICENSE LICENSE.zh-CN.md LICENSE.ja.md; do
  [ -f "$f" ] || note "缺少 $f"
done
for f in LICENSE.zh-CN.md LICENSE.ja.md; do
  [ -f "$f" ] || continue
  if ! head -6 "$f" | grep -q "LICENSE" || ! head -6 "$f" | grep -qE "参考译本|参考訳"; then
    note "$f 顶部需注明「非正式参考译本，以英文原文为准」"
  fi
done
[ -f LICENSE.zh-CN.md ] && [ -f LICENSE.ja.md ] && pass "英文原文 + 中/日参考译本"


# 第三方条款：每个原文都必须有两种「参考译本」，且译本开头声明以原文为准
echo "[licenses]"
before=$fail
check_translation() {
  # $1 原文文件名（权威）  $2... 译本
  local original=$1; shift
  [ -f "licenses/$original" ] || note "缺少原文 licenses/$original"
  for t in "$@"; do
    local f="licenses/$t"
    if [ ! -f "$f" ]; then
      note "缺少译本 $f"
      continue
    fi
    if ! head -8 "$f" | grep -qE "参考译本|参考訳|reference translation"; then
      note "$f 顶部需声明「非正式参考译本」"
    fi
    if ! head -8 "$f" | grep -qF "$original"; then
      note "$f 顶部需指明权威原文 $original"
    fi
  done
}
check_translation VOICEVOX-VOICE-MODEL-TERMS.txt VOICEVOX-VOICE-MODEL-TERMS.zh-CN.md VOICEVOX-VOICE-MODEL-TERMS.en.md
check_translation VOICEVOX-ONNXRUNTIME-TERMS.txt VOICEVOX-ONNXRUNTIME-TERMS.zh-CN.md VOICEVOX-ONNXRUNTIME-TERMS.en.md
check_translation VOICEVOX-CORE-MIT.txt VOICEVOX-CORE-MIT.zh-CN.md VOICEVOX-CORE-MIT.ja.md
check_translation ZUNKO-VOICE-TERMS.txt ZUNKO-VOICE-TERMS.zh-CN.md ZUNKO-VOICE-TERMS.en.md
check_translation OPEN-JTALK-DIC-COPYING.txt OPEN-JTALK-DIC-COPYING.zh-CN.md OPEN-JTALK-DIC-COPYING.ja.md
# ずん子系音源規約：必须标注出处与取得日，并保留「共通規約」正文（缺了等于只给了链接）
grep -q "zunko.jp/con_ongen_kiyaku.html" licenses/ZUNKO-VOICE-TERMS.txt \
  || note "licenses/ZUNKO-VOICE-TERMS.txt 缺少出处 URL"
grep -q "音源についての共通規約" licenses/ZUNKO-VOICE-TERMS.txt \
  || note "licenses/ZUNKO-VOICE-TERMS.txt 缺少「音源についての共通規約」正文"
grep -q "ZUNKO-VOICE-TERMS.txt" licenses/README.md \
  || note "licenses/README.md 索引里没有 ZUNKO-VOICE-TERMS.txt"
[ -f licenses/README.md ] || note "缺少 licenses/README.md（译本索引）"
[ "$fail" -eq "$before" ] && pass "条款原文 + 中/英/日参考译本齐备"

# AI 规范采纳与披露：必须写明采纳版本、上游地址、最后更新时间，否则文件会随上游漂移
echo "[ai-spec]"
before=$fail
[ -f docs/AI-DEVELOPMENT-GUIDELINES.md ] && grep -q "v1.0.0" docs/AI-DEVELOPMENT-GUIDELINES.md \
  || note "docs/AI-DEVELOPMENT-GUIDELINES.md 未写明采纳的上游版本（v1.0.0）"
grep -q "github.com/styisme/ai-development-guidelines" docs/AI-DEVELOPMENT-GUIDELINES.md 2>/dev/null \
  || note "docs/AI-DEVELOPMENT-GUIDELINES.md 缺少上游地址与 CC BY 4.0 署名"
grep -qE "最后更新：20[0-9]{2}-|Last updated: 20[0-9]{2}-" AI_DISCLOSURE.md AI_DISCLOSURE.en.md 2>/dev/null \
  || note "AI_DISCLOSURE 缺少「最后更新」日期"
[ -f .github/PULL_REQUEST_TEMPLATE.md ] && grep -q "AI 参与" .github/PULL_REQUEST_TEMPLATE.md \
  || note "PR 模板缺少 AI 参与三项检查"
[ "$fail" -eq "$before" ] && pass "AI 规范采纳信息与披露齐全"

echo
if [ "$fail" -ne 0 ]; then
  echo "文档五语自检失败：$fail 项"
  exit 1
fi
echo "文档五语自检通过"
