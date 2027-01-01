#!/bin/sh
set -eu

script_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
build_file="$script_dir/app/build.gradle.kts"

current_version=$(sed -n 's/^[[:space:]]*versionCode = \([0-9][0-9]*\)[[:space:]]*$/\1/p' "$build_file")
case "$current_version" in
    ''|*[!0-9]*)
        printf 'Could not find a single numeric versionCode in %s\n' "$build_file" >&2
        exit 1
        ;;
esac

new_version=$((current_version + 1))
tmp_file=$(mktemp "${TMPDIR:-/tmp}/bump_version.XXXXXX")
trap 'rm -f "$tmp_file"' EXIT

awk -v new_version="$new_version" '
    /^[[:space:]]*versionCode = [0-9]+[[:space:]]*$/ {
        sub(/[0-9]+/, new_version)
    }
    { print }
' "$build_file" > "$tmp_file"

cat "$tmp_file" > "$build_file"
rm -f "$tmp_file"
trap - EXIT

printf 'versionCode: %s -> %s\n' "$current_version" "$new_version"
