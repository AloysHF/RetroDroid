#!/usr/bin/env bash
# Builds every libretro core for Android and aggregates their profiles.
#
# Sources are taken from $RETRODROID_<ID>_SOURCE when set (to build a local
# checkout), otherwise each repository's default branch is cloned into
# build/sources/<id>.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JNI_LIBS="$ROOT/android/app/src/main/jniLibs"
PROFILES="$ROOT/build/cores"
SOURCES="$ROOT/build/sources"

CORE_IDS=(native32 coolbar dingoo hyperscan lavax playdia spmp8000 wqx bbk mrp snowfish vxp zmaee jra)
CORE_REPOS=(
  "AloysHF/Native32Emu"
  "AloysHF/CoolbarEmu"
  "AloysHF/DingooEmu"
  "AloysHF/HyperScanEmu"
  "AloysHF/LavaXEmu"
  "AloysHF/PlaydiaEmu"
  "AloysHF/SPMP8000Emu"
  "AloysHF/WQXEmu"
  "AloysHF/BBKEmu"
  "AloysHF/MrpEmu"
  "AloysHF/SnowFishEmu"
  "AloysHF/VxpEmu"
  "AloysHF/ZmaeeEmu"
  "AloysHF/JraEmu"
)

core_head() {
  local repo="$1" sha
  sha="$(git ls-remote "https://github.com/$repo.git" HEAD 2>/dev/null | awk 'NR == 1 { print $1 }')"
  if [[ -z "$sha" ]]; then
    echo "cannot resolve HEAD of $repo" >&2
    return 1
  fi
  echo "$sha"
}

core_revisions() {
  local repo sha
  for repo in "${CORE_REPOS[@]}"; do
    sha="$(core_head "$repo")" || return 1
    echo "$repo $sha"
  done
}

# Prints a JSON matrix of every core ({include: [{id, repo}]}) for the CI
# workflow that builds each core in its own job.
if [[ "${1:-}" == "--matrix" ]]; then
  printf '{"include":['
  for index in "${!CORE_IDS[@]}"; do
    if (( index > 0 )); then
      printf ','
    fi
    printf '{"id":"%s","repo":"%s"}' "${CORE_IDS[$index]}" "${CORE_REPOS[$index]}"
  done
  printf ']}\n'
  exit 0
fi

# Prints a key covering only the HEAD commit of every core repository. The
# nightly workflow uses it to tell whether any core has changed since the
# published release.
if [[ "${1:-}" == "--core-revisions" ]]; then
  revisions="$(core_revisions)"
  echo "cores-$(printf '%s\n' "$revisions" | git hash-object --stdin)"
  exit 0
fi

if [[ -f "$ROOT/cores/local.env" ]]; then
  # shellcheck disable=SC1091
  source "$ROOT/cores/local.env"
fi

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  ANDROID_SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [[ -z "$ANDROID_SDK" && -f "$ROOT/android/local.properties" ]]; then
    ANDROID_SDK="$(sed -n 's/^sdk\.dir=//p' "$ROOT/android/local.properties" | tr -d '\r')"
  fi
  if [[ -n "$ANDROID_SDK" && -d "$ANDROID_SDK/ndk" ]]; then
    ANDROID_NDK_HOME="$ANDROID_SDK/ndk/$(ls "$ANDROID_SDK/ndk" | sort -V | tail -1)"
  fi
fi
export ANDROID_NDK_HOME

if [[ -z "${ANDROID_NDK_HOME:-}" || ! -d "$ANDROID_NDK_HOME" ]]; then
  echo "ANDROID_NDK_HOME is not set and no NDK was found in the Android SDK." >&2
  exit 1
fi

ndk_revision() {
  local rev="unknown"
  if [[ -f "$ANDROID_NDK_HOME/source.properties" ]]; then
    local parsed
    parsed="$(sed -n 's/^Pkg\.Revision *= *//p' "$ANDROID_NDK_HOME/source.properties" | tr -d '\r' | head -n 1)"
    if [[ -n "$parsed" ]]; then
      rev="$parsed"
    fi
  fi
  echo "$rev"
}

# Prints a cache key for a single core: this script, the Rust toolchain, the
# NDK revision and that repository's HEAD commit. CI caches each core's
# compiled library and profile under its own key so updating one core only
# rebuilds that core.
if [[ "${1:-}" == "--core-cache-key" ]]; then
  want="${2:-}"
  repo=""
  for index in "${!CORE_IDS[@]}"; do
    if [[ "${CORE_IDS[$index]}" == "$want" ]]; then
      repo="${CORE_REPOS[$index]}"
      break
    fi
  done
  if [[ -z "$repo" ]]; then
    echo "Unknown core: $want" >&2
    exit 1
  fi
  sha="$(core_head "$repo")"
  payload="$(git hash-object "$0")"
  payload+=$'\n'"$(rustc --version 2>/dev/null || echo "rustc unavailable")"
  payload+=$'\n'"ndk $(ndk_revision)"
  payload+=$'\n'"$repo $sha"
  echo "core-$want-$(printf '%s\n' "$payload" | git hash-object --stdin)"
  exit 0
fi

mkdir -p "$JNI_LIBS" "$PROFILES" "$SOURCES"

selected=("$@")

resolve_source() {
  local id="$1" repo="$2"
  local var="RETRODROID_$(echo "$id" | tr '[:lower:]' '[:upper:]')_SOURCE"
  local override="${!var:-}"
  if [[ -n "$override" ]]; then
    if [[ ! -d "$override" ]]; then
      echo "  $var points to a missing directory: $override" >&2
      return 1
    fi
    echo "$override"
    return 0
  fi

  local dest="$SOURCES/$id"
  if [[ ! -d "$dest/.git" ]]; then
    echo "  cloning https://github.com/$repo.git" >&2
    git clone --depth 1 "https://github.com/$repo.git" "$dest" >&2 || return 1
  fi
  echo "$dest"
}

package_of() {
  local manifest="$1/Cargo.toml"
  awk '
    /^\[package\]/ { in_package = 1; next }
    /^\[/ { in_package = 0 }
    in_package && /^name[[:space:]]*=/ {
      sub(/^name[[:space:]]*=[[:space:]]*/, "")
      gsub(/"/, "")
      gsub(/[[:space:]]+$/, "")
      print
      exit
    }
  ' "$manifest"
}

build_core() {
  local id="$1" repo="$2"
  local src profile crate_dir package
  src="$(resolve_source "$id" "$repo")"

  profile="$(find "$src/crates" -maxdepth 2 -name android.json -print -quit 2>/dev/null || true)"
  if [[ -z "$profile" ]]; then
    echo "  no crates/*/android.json found in $src" >&2
    return 1
  fi
  crate_dir="$(dirname "$profile")"
  package="$(package_of "$crate_dir")"
  if [[ -z "$package" ]]; then
    echo "  cannot read the crate package name from $crate_dir/Cargo.toml" >&2
    return 1
  fi

  echo "==> $id ($package)"
  (
    cd "$src"
    RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384" \
      cargo ndk -t arm64-v8a -t x86_64 -o "$JNI_LIBS" build --release -p "$package"
  ) || return 1

  cp "$profile" "$PROFILES/$id.json"
}

selected_ids=()
selected_repos=()
for index in "${!CORE_IDS[@]}"; do
  id="${CORE_IDS[$index]}"
  if [[ ${#selected[@]} -gt 0 ]]; then
    match=0
    for want in "${selected[@]}"; do
      [[ "$want" == "$id" ]] && match=1
    done
    [[ "$match" == 1 ]] || continue
  fi
  selected_ids+=("$id")
  selected_repos+=("${CORE_REPOS[$index]}")
done

if [[ ${#selected_ids[@]} -eq 0 ]]; then
  echo "No cores matched: ${selected[*]}" >&2
  exit 1
fi

# CI sets this when the workflow restored a core cache; verify the cached
# profiles and libraries are complete and skip compiling if so.
if [[ "${RETRODROID_CORES_CACHED:-0}" == "1" ]]; then
  cache_ok=1
  for id in "${selected_ids[@]}"; do
    profile="$PROFILES/$id.json"
    if [[ ! -f "$profile" ]]; then
      echo "Cached core builds are missing $profile" >&2
      cache_ok=0
      break
    fi
    so="$(sed -n 's/.*"so_name"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$profile" | head -n 1)"
    if [[ -z "$so" ]]; then
      echo "Cached core profile $profile has no so_name" >&2
      cache_ok=0
      break
    fi
    for abi in arm64-v8a x86_64; do
      if [[ ! -f "$JNI_LIBS/$abi/$so" ]]; then
        echo "Cached core builds are missing $abi/$so" >&2
        cache_ok=0
        break
      fi
    done
    [[ "$cache_ok" == "1" ]] || break
  done
  if [[ "$cache_ok" == "1" ]]; then
    echo "==> using cached core builds"
    if [[ "${RETRODROID_SKIP_REGISTRY:-0}" != "1" ]]; then
      node "$ROOT/scripts/gen-registry.mjs"
    fi
    exit 0
  fi
  echo "Cached core builds are incomplete; rebuilding" >&2
fi

# Cores are independent, so build several at once. Each core's output is
# captured to a log and replayed in order once the builds finish.
JOBS="${RETRODROID_CORES_JOBS:-}"
if [[ -z "$JOBS" ]]; then
  JOBS=2
  if command -v nproc >/dev/null 2>&1; then
    JOBS="$(nproc)"
  elif command -v sysctl >/dev/null 2>&1; then
    JOBS="$(sysctl -n hw.ncpu 2>/dev/null || echo 2)"
  fi
  if (( JOBS > 4 )); then
    JOBS=4
  fi
  if (( JOBS < 1 )); then
    JOBS=1
  fi
fi

log_dir="$(mktemp -d)"
trap 'rm -rf "$log_dir"' EXIT

pids=()
for index in "${!selected_ids[@]}"; do
  id="${selected_ids[$index]}"
  repo="${selected_repos[$index]}"
  (
    if build_core "$id" "$repo" >"$log_dir/$id.log" 2>&1; then
      echo 0 >"$log_dir/$id.status"
    else
      echo 1 >"$log_dir/$id.status"
    fi
  ) &
  pids+=("$!")
  while (( $(jobs -rp | wc -l) >= JOBS )); do
    sleep 0.2
  done
done
for pid in "${pids[@]}"; do
  wait "$pid" || true
done

built=()
failed=()
for id in "${selected_ids[@]}"; do
  if [[ -f "$log_dir/$id.log" ]]; then
    cat "$log_dir/$id.log"
  fi
  if [[ "$(cat "$log_dir/$id.status" 2>/dev/null || echo 1)" == "0" ]]; then
    built+=("$id")
  else
    failed+=("$id")
  fi
done

if [[ ${#failed[@]} -gt 0 ]]; then
  if [[ "${RETRODROID_SKIP_MISSING:-0}" == "1" ]]; then
    for id in "${failed[@]}"; do
      echo "  skipping $id: no Android profile available yet" >&2
    done
  else
    echo "Core build failed: ${failed[*]}" >&2
    exit 1
  fi
fi

if [[ ${#built[@]} -eq 0 ]]; then
  echo "No cores matched: ${selected[*]}" >&2
  exit 1
fi

if [[ "${RETRODROID_SKIP_REGISTRY:-0}" != "1" ]]; then
  node "$ROOT/scripts/gen-registry.mjs"
fi
