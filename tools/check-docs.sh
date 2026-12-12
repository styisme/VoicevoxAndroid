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

# 版本与用例数一致：五语 README/CHANGELOG 的版本、versionCode、单元测试条数必须与
# app/build.gradle.kts 一致，且五种语言之间不得互相矛盾（0.45.0 就出现过三语都改了、剩下一语没改）。
echo "[consistency]"
before=$fail
V=$(grep -m1 -oE 'versionName *= *"[^"]+"' app/build.gradle.kts | sed -E 's/.*"([^"]+)".*/\1/')
C=$(grep -m1 -oE 'versionCode *= *[0-9]+' app/build.gradle.kts | grep -oE '[0-9]+')
if [ -z "$V" ] || [ -z "$C" ]; then
  note "读不到 app/build.gradle.kts 里的 versionName / versionCode"
else
  for suffix in .md .zh-TW.md .en.md .ja.md .ko.md; do
    f="README$suffix"
    grep -qF "badge/version-$V-green.svg" "$f" || note "$f 版本徽章不是 $V"
    grep -qF "versionCode $C" "$f" || note "$f 缺少 versionCode $C"
  done
  for suffix in .md .zh-TW.md .en.md .ja.md .ko.md; do
    f="CHANGELOG$suffix"
    grep -qE "^## \[$V\]" "$f" || note "$f 最新版本段不是 [$V]"
  done
fi

# 从一行文字里抽出用例数：中文/繁中「N 例」，英文「N cases」，日文「N 件」，韩文「N건」
count_in() {
  local line=$1 suffix=$2 pat
  case $suffix in
    .md|.zh-TW.md) pat='[0-9]+ 例' ;;
    .en.md) pat='[0-9]+ cases' ;;
    .ja.md) pat='[0-9]+ 件' ;;
    .ko.md) pat='[0-9]+건' ;;
    *) return 1 ;;
  esac
  printf '%s' "$line" | grep -m1 -oE "$pat" | grep -oE '[0-9]+' | head -1
}

# CI 跑的是 testDebugUnitTest，本地常跑 testReleaseUnitTest，两个目录谁先有就用谁
xml_dir=""
for d in app/build/test-results/testReleaseUnitTest app/build/test-results/testDebugUnitTest; do
  [ -d "$d" ] && { xml_dir=$d; break; }
done
actual=""
if [ -n "$xml_dir" ]; then
  actual=$(grep -ho 'tests="[0-9]*"' "$xml_dir"/*.xml 2>/dev/null | grep -oE '[0-9]+' | awk '{s+=$1} END{print s+0}')
fi

counts=()
for suffix in .md .zh-TW.md .en.md .ja.md .ko.md; do
  line=$(grep -m1 "testReleaseUnitTest" "README$suffix" || true)
  n=$(count_in "$line" "$suffix" || true)
  if [ -z "${n:-}" ]; then
    note "README$suffix 的 testReleaseUnitTest 行没有写明用例数"
  else
    counts+=("$n")
    [ -n "$actual" ] && [ "$n" != "$actual" ] && note "README$suffix 写 $n 例，实际单测 $actual 例"
  fi
  dc="docs/DEVELOPMENT-CONSTRAINTS$suffix"
  # 直接找带数字的第一行，避免抓到「单测覆盖…」这类不含条数的句子
  case $suffix in
    .md|.zh-TW.md) dpat='[0-9]+ 例' ;;
    .en.md) dpat='[0-9]+ cases' ;;
    .ja.md) dpat='[0-9]+ 件' ;;
    .ko.md) dpat='[0-9]+건' ;;
    *) dpat='[0-9]+ 例' ;;
  esac
  dline=$(grep -m1 -E "$dpat" "$dc" || true)
  dn=$(printf '%s' "$dline" | grep -m1 -oE "$dpat" | grep -oE '[0-9]+' | head -1)
  if [ -z "${dn:-}" ]; then
    note "$dc 没有写明用例数"
  elif [ "$dn" != "$n" ]; then
    note "$dc 写 $dn 例，README$suffix 写 $n 例"
  fi
done
if [ "${#counts[@]}" -eq 5 ]; then
  uniq_count=$(printf '%s\n' "${counts[@]}" | sort -u | wc -l | tr -d ' ')
  [ "$uniq_count" -eq 1 ] || note "五语 README 的用例数互不一致：${counts[*]}"
fi

# wiki 是独立仓库，本地副本在的话顺带对齐；CI 只检仓库本身
wiki_dir=../VoicevoxAndroid.wiki
if [ -d "$wiki_dir" ]; then
  if [ -n "$V" ] && [ -n "$C" ]; then
    for w in "" -zh-TW -en -ja -ko; do
      f="$wiki_dir/Home$w.md"
      [ -f "$f" ] || { note "wiki 缺少 Home$w.md"; continue; }
      grep -qF "badge/version-$V-green.svg" "$f" || note "wiki Home$w.md 版本徽章不是 $V"
      grep -qF "versionCode $C" "$f" || note "wiki Home$w.md 缺少 versionCode $C"
    done
  fi
fi

[ "$fail" -eq "$before" ] && pass "版本、versionCode 与用例数五语一致（${counts[*]}）"

echo
if [ "$fail" -ne 0 ]; then
  echo "文档五语自检失败：$fail 项"
  exit 1
fi
echo "文档五语自检通过"
