#!/usr/bin/env bash
# 本机 Gradle / Android SDK 路径放在未跟踪的 gradle-env.local.sh 中。
# 复制该文件并填写本机路径后再执行构建。
set -e

GRADLE_ENV_LOCAL="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/gradle-env.local.sh"
if [[ ! -f "$GRADLE_ENV_LOCAL" ]]; then
  echo "缺少本机配置：$GRADLE_ENV_LOCAL" >&2
  echo "请复制 gradle-env.local.sh.example 并填写本机路径。" >&2
  return 1 2>/dev/null || exit 1
fi

# shellcheck disable=SC1090
source "$GRADLE_ENV_LOCAL"
: "${JAVA_HOME:?gradle-env.local.sh 必须设置 JAVA_HOME}"
: "${ANDROID_HOME:?gradle-env.local.sh 必须设置 ANDROID_HOME}"
: "${GRADLE_BIN:?gradle-env.local.sh 必须设置 GRADLE_BIN}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
export PATH="${JAVA_HOME}/bin:${PATH}"
