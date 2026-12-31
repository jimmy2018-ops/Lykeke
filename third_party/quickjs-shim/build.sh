#!/usr/bin/env bash
# 重建 strtof 垫片 .so（四个 ABI 一次编完）
#
# 用法：
#   bash third_party/quickjs-shim/build.sh
#   或指定 NDK：ANDROID_NDK_ROOT=/path/to/ndk bash third_party/quickjs-shim/build.sh
#
# 前置：装一个稳定版 NDK（实测 21.4.7075529 可用）
#   "C:/Users/LI/AppData/Local/Android/Sdk/cmdline-tools/latest/bin/sdkmanager.bat" "ndk;21.4.7075529"
#
# 为什么是脚本而不是 Gradle externalNativeBuild：垫片是几 KB 的固定产物，
# 每个 ABI 编出来的 .so 都随仓库提交。挂进 Gradle 会强制所有构建者装 NDK，
# 而改这几行 C 的机会很少，让全体开发者为它付出环境成本不划算。
#
# 产物落在 app/src/main/jniLibs/<abi>/libstrtofshim.so，改完要一起提交。

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
SRC="$HERE/strtof_shim.c"
OUT="$REPO/app/src/main/jniLibs"

# NDK 位置：环境变量优先，其次按 sdk.dir 推默认路径。
if [[ -z "${ANDROID_NDK_ROOT:-}" ]]; then
  SDK_DIR="$(grep -E '^sdk\.dir=' "$REPO/local.properties" 2>/dev/null | cut -d= -f2- | tr -d '\r' || true)"
  if [[ -z "$SDK_DIR" ]]; then
    echo "缺少 NDK：请设置 ANDROID_NDK_ROOT，或在 local.properties 里写 sdk.dir" >&2
    exit 1
  fi
  ANDROID_NDK_ROOT="$SDK_DIR/ndk/21.4.7075529"
fi

BIN="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt"
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) BIN="$BIN/windows-x86_64/bin" ;;
  Darwin)               BIN="$BIN/darwin-x86_64/bin" ;;
  *)                    BIN="$BIN/linux-x86_64/bin" ;;
esac

if [[ ! -d "$BIN" ]]; then
  echo "找不到 NDK 工具链：$BIN" >&2
  echo "装 NDK 21.4.7075529 后重跑，或用 ANDROID_NDK_ROOT 指定已有 NDK" >&2
  exit 1
fi

# 每个 ABI 一行：目录名 | clang 前缀 | 最低 API
#
# API 取值说明：armeabi-v7a 与 x86 用 19（目标机型 Android 4.4），
# arm64-v8a 与 x86_64 的 ABI 本身就晚于 API 19，按各自的最低值编。
# 垫片只依赖 libc 的 strtod/wcstod 一类老符号，两端语义相同。
TARGETS=(
  "armeabi-v7a|armv7a-linux-androideabi19|19"
  "arm64-v8a|aarch64-linux-android21|21"
  "x86|i686-linux-android19|19"
  "x86_64|x86_64-linux-android21|21"
)

for target in "${TARGETS[@]}"; do
  IFS='|' read -r abi prefix api <<< "$target"
  mkdir -p "$OUT/$abi"
  clang="$BIN/${prefix}-clang"
  [[ -x "$clang" ]] || clang="$clang.cmd"
  echo "==> $abi (API $api)"
  "$clang" -shared -fPIC -O2 -fvisibility=default \
    -o "$OUT/$abi/libstrtofshim.so" "$SRC" -lm
done

echo "完成。产物："
ls -l "$OUT"/*/libstrtofshim.so
