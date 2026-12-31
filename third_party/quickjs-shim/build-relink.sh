#!/usr/bin/env bash
# 重链 QuickJS 封装库的 Android 版 .so（四个 ABI 一次编完）
#
# 为什么需要重链：上游发布的 AAR 里的 libquickjs-android-wrapper.so 由 NDK r26b 编出，
# 按 API 21 的 bionic 产出符号引用；本工程 minSdk 是 19（Android 4.4 车机），
# 直接加载会在 dlopen 阶段报 cannot locate symbol "strtof"。
# 详见 evidence/API19-PROMISE-EVIDENCE.md（上一轮实测记录）。
#
# 对策分两步，缺一不可：
#   ① 用 __ANDROID_API__=19 重新编译主库；
#   ② 主库显式 -lstrtofshim，于是 libstrtofshim.so 成为它的 DT_NEEDED 依赖。
#      API 19 的 linker 只沿「同一条 soinfo 局部链」找符号，预加载 / RTLD_GLOBAL 都不生效，
#      唯有写成依赖才能让主库在同一个局部链里解析到垫片导出的 strtof。
#      垫片源码见同目录 strtof_shim.c，编法见 build.sh。
#
# 前置：
#   · NDK 21.4.7075529（clang 9.0.9）
#   · 本目录的 libstrtofshim.so（先跑 build.sh）
#   · 上游封装库源码（见 README.md 的仓库地址与 commit 哈希）
#
# 用法：
#   bash third_party/quickjs-shim/build-relink.sh <上游源码目录>
#
# 产物落在 app/src/main/jniLibs/<abi>/libquickjs-android-wrapper.so，随仓库提交。

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
OUT="$REPO/app/src/main/jniLibs"

SRC_ROOT="${1:-}"
if [[ -z "$SRC_ROOT" ]]; then
  echo "用法：bash third_party/quickjs-shim/build-relink.sh <上游源码目录>" >&2
  echo "该目录下应有 wrapper-android/src/main/cpp/ 与 native/{cpp,quickjs}/" >&2
  echo "仓库地址与 commit 哈希见同目录 README.md" >&2
  exit 1
fi
SRC_ROOT="$(cd "$SRC_ROOT" && pwd)"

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
  exit 1
fi

# QuickJS 的 VERSION 文件没有扩展名，Windows 大小写不敏感会让 libc++ 的
# #include <version> 命中它，报 expected unqualified-id。编之前改名，编完改回来。
QJS_DIR="$SRC_ROOT/native/quickjs"
QJS_VERSION_FILE="$QJS_DIR/VERSION"
QJS_VERSION_HIDDEN="$QJS_DIR/VERSION.qjsbuild"
restore_version_file() {
  [[ -f "$QJS_VERSION_HIDDEN" && ! -f "$QJS_VERSION_FILE" ]] && mv "$QJS_VERSION_HIDDEN" "$QJS_VERSION_FILE"
  return 0
}
trap restore_version_file EXIT

# 保留改名状态，供恢复时判断「本来就是隐藏名」。
WAS_HIDDEN=0
if [[ ! -f "$QJS_VERSION_FILE" ]]; then
  if [[ -f "$QJS_VERSION_HIDDEN" ]]; then
    WAS_HIDDEN=1
  else
    echo "缺 QuickJS 版本文件：$QJS_VERSION_FILE" >&2
    exit 1
  fi
fi

QJS_VERSION="$(sed -e 's/[[:space:]]*$//' "${QJS_VERSION_FILE}" 2>/dev/null \
  || sed -e 's/[[:space:]]*$//' "$QJS_VERSION_HIDDEN")"

# 改名只在需要时发生：本来就隐藏的保持隐藏，避免「脚本改回原名」把构建者工作区改脏。
prepare_version_file() {
  if [[ $WAS_HIDDEN -eq 0 && -f "$QJS_VERSION_FILE" ]]; then
    mv "$QJS_VERSION_FILE" "$QJS_VERSION_HIDDEN"
  fi
  return 0
}

# 上游三层源码：quickjs 内核（C）、C++ 封装、Android JNI 桥（C++）。
# 分两组是因为 C 源必须走 C 前端：quickjs 内核里有大量 C 语法的生命周期
# 长短限定符与隐式转换，被当成 C++ 编会直接报错。
C_SOURCES=(
  "$QJS_DIR/quickjs.c"
  "$QJS_DIR/cutils.c"
  "$QJS_DIR/libbf.c"
  "$QJS_DIR/libregexp.c"
  "$QJS_DIR/libunicode.c"
)
CXX_SOURCES=(
  "$SRC_ROOT/native/cpp/quickjs_wrapper.cpp"
  "$SRC_ROOT/native/cpp/quickjs_context_jni.cpp"
  "$SRC_ROOT/wrapper-android/src/main/cpp/quickjs_android.cpp"
)
for f in "${C_SOURCES[@]}" "${CXX_SOURCES[@]}"; do
  [[ -f "$f" ]] || { echo "缺源文件：$f" >&2; exit 1; }
done

INCLUDES=(
  "-I$QJS_DIR"
  "-I$SRC_ROOT/native/cpp"
  "-I$SRC_ROOT/native"
  "-I$SRC_ROOT/wrapper-android/src/main/cpp"
)

# 与上游 CMakeLists 对齐的两个宏：版本串与 BigInt/BigFloat 支持。
DEFINES=(
  "-DCONFIG_VERSION=\"$QJS_VERSION\""
  "-DCONFIG_BIGNUM"
  "-DIS_ANDROID=TRUE"
)

# 每个 ABI 一行：目录名 | clang target 三元组 | 最低 API
#
# API 取值说明：armeabi-v7a 与 x86 用 19（目标机型 Android 4.4）；
# arm64-v8a 与 x86_64 的 ABI 本身就晚于 API 19，按各自的最低值 21 编。
# 每个 ABI 一行：目录名 | NDK 编译器前缀（已带 API 级别）| 最低 API
#
# 前缀即 NDK 的 <target><api> 命名：armv7a-linux-androideabi19-clang 表示
# armeabi-v7a 且 __ANDROID_API__=19。用带后缀的包装器而不是 -target 手拼，
# 是为了让编译器自己带对 sysroot。
#
# API 取值说明：armeabi-v7a 与 x86 用 19（目标机型 Android 4.4）；
# arm64-v8a 与 x86_64 的 ABI 本身就晚于 API 19，按各自的最低值 21 编。
TARGETS=(
  "armeabi-v7a|armv7a-linux-androideabi19|19"
  "arm64-v8a|aarch64-linux-android21|21"
  "x86|i686-linux-android19|19"
  "x86_64|x86_64-linux-android21|21"
)

# 产物必须能加载 API 19 系统上仅有 libc/libm/libdl/liblog 的老符号集合，
# 因此**静态链接 libc++**：API 19 的系统镜像没有 libc++_shared.so，
# 动态链接它会让主库多出一个车机上根本找不到的 DT_NEEDED。
BUILD_DIR="$(mktemp -d)"
cleanup() {
  # 原本就隐藏的就不还原：脚本不改动构建者已有的工作区状态。
  if [[ $WAS_HIDDEN -eq 0 ]]; then
    restore_version_file
  fi
  rm -rf "$BUILD_DIR"
}
trap cleanup EXIT

prepare_version_file

for target in "${TARGETS[@]}"; do
  IFS='|' read -r abi prefix api <<< "$target"
  # 用带 API 后缀的包装器（<prefix>-clang*）：它把 target 三元组、API 级别与
  # sysroot 三件事一起定好。不用 --target 手拼——链接时缺 sysroot 会找不到
  # crtbegin_so.o / -llog / -lc++。
  clang="$BIN/${prefix}-clang"
  clangxx="$BIN/${prefix}-clang++"
  [[ -x "$clang" ]] || clang="$clang.cmd"
  [[ -x "$clangxx" ]] || clangxx="$clangxx.cmd"
  [[ -x "$clang" ]] || { echo "找不到编译器：$clang" >&2; exit 1; }
  [[ -x "$clangxx" ]] || { echo "找不到编译器：$clangxx" >&2; exit 1; }

  OBJ_DIR="$BUILD_DIR/$abi"
  mkdir -p "$OUT/$abi" "$OBJ_DIR"
  echo "==> $abi (API $api)"

  # C 源走 clang（C 前端），C++ 源走 clang++；逐个出 .o 再一次性链接。
  CFLAGS=(-fPIC -O2 -fvisibility=hidden "${DEFINES[@]}" "${INCLUDES[@]}")
  CXXFLAGS=(-fPIC -O2 -fvisibility=hidden -fvisibility-inlines-hidden \
            "${DEFINES[@]}" "${INCLUDES[@]}" -std=c++11)

  OBJECTS=()
  for f in "${C_SOURCES[@]}"; do
    o="$OBJ_DIR/$(basename "${f%.c}").o"
    "$clang" "${CFLAGS[@]}" -c "$f" -o "$o"
    OBJECTS+=("$o")
  done
  for f in "${CXX_SOURCES[@]}"; do
    o="$OBJ_DIR/$(basename "${f%.cpp}").o"
    "$clangxx" "${CXXFLAGS[@]}" -c "$f" -o "$o"
    OBJECTS+=("$o")
  done

  # 链接：-lstrtofshim 把垫片写成主库的 DT_NEEDED 依赖（API 19 linker 只沿同一
  # 局部链找符号，预加载 / RTLD_GLOBAL 都不生效）；-static-libstdc++ 让 libc++
  # 进产物，避免运行时要求车机上并不存在的 libc++_shared.so。
  "$clangxx" -shared -static-libstdc++ \
    "${OBJECTS[@]}" \
    -o "$OUT/$abi/libquickjs-android-wrapper.so" \
    -L"$OUT/$abi" -lstrtofshim -llog -lm -ldl \
    -Wl,-z,max-page-size=16384 \
    -Wl,-rpath-link,"$OUT/$abi"

  # strip：保留 .dynsym，去掉调试与符号表。四个 ABI 合计从 ~9MB 降到 ~5MB。
  # llvm-strip 是全 ABI 通用的那一份，不必按 ABI 找包装器。
  strip="$BIN/llvm-strip"
  [[ -x "$strip" ]] || strip="$strip.exe"
  [[ -x "$strip" ]] || strip="$strip.cmd"
  "$strip" --strip-unneeded "$OUT/$abi/libquickjs-android-wrapper.so"

  echo "    size=$(stat -c%s "$OUT/$abi/libquickjs-android-wrapper.so" 2>/dev/null || stat -f%z "$OUT/$abi/libquickjs-android-wrapper.so")"
done

echo
echo "完成。产物："
ls -l "$OUT"/*/libquickjs-android-wrapper.so
