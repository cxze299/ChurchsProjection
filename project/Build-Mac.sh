#!/usr/bin/env bash
set -euo pipefail

project_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
version="${1:-}"

if [[ "$(uname -s)" != Darwin ]]; then
    echo "此脚本需要在 macOS 上运行。" >&2
    exit 1
fi

if [[ $# -ne 1 || ! "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "用法：$0 <版本号，例如 1.0.13>" >&2
    exit 2
fi

if [[ -z "${JAVA_HOME:-}" ]]; then
    JAVA_HOME="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
fi
if [[ -z "$JAVA_HOME" || ! -x "$JAVA_HOME/bin/javac" ]] ||
   ! "$JAVA_HOME/bin/javac" -version 2>&1 | /usr/bin/grep -Eq '^javac 21([.+-]|$)'; then
    echo "需要 JDK 21。请安装 JDK 或将 JAVA_HOME 指向本机 JDK 21。" >&2
    exit 1
fi
export JAVA_HOME

gradle="${CHURCHPRESENTER_GRADLE:-$project_dir/gradlew}"
args=(-p "$project_dir" --quiet --build-cache "-PchurchPresenterVersion=$version")
local_init="${GRADLE_USER_HOME:-$HOME/.gradle}/churchpresenter/local-macos.init.gradle"
if [[ -n "${CHURCHPRESENTER_GRADLE_INIT:-}" ]]; then
    args+=("--init-script" "$CHURCHPRESENTER_GRADLE_INIT")
elif [[ -f "$local_init" ]]; then
    args+=("--init-script" "$local_init")
fi

log_dir="$project_dir/composeApp/build/local-build-logs"
mkdir -p "$log_dir"
log="$log_dir/macos-$version.log"
printf '正在构建 ChurchPresenter %s，日志见 %s\n' "$version" "$log"
if ! "$gradle" "${args[@]}" :composeApp:packageFastDmg >"$log" 2>&1; then
    tail -n 40 "$log" >&2
    exit 1
fi

output="$project_dir/composeApp/build/compose/binaries/main"
app="$output/app/ChurchPresenter.app"
dmg="$output/dmg/ChurchPresenter-$version.dmg"
[[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$app/Contents/Info.plist")" == "$version" ]]
codesign --verify --deep --strict "$app" >>"$log" 2>&1
hdiutil verify "$dmg" >>"$log" 2>&1
printf '%s\n%s\n' "$app" "$dmg"
