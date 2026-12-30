#!/bin/sh
# Applies local fixes to the git submodules.
#
# The submodules track upstream repos, so our changes cannot be committed
# there. They live here as patches instead and get applied after checkout.
# Run from the repo root: sh patches/apply.sh
#
# A patch that no longer applies usually means upstream fixed it themselves.
# Check, then delete the patch file.
set -e

# Absolute, so it stays correct wherever the script is invoked from
root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)

apply() {
    name="$2"
    submodule="$root/$1"
    patch="$root/patches/$2"

    if [ ! -d "$submodule" ]; then
        echo "missing submodule: $1 (run: git submodule update --init --recursive)" >&2
        exit 1
    fi

    if git -C "$submodule" apply --reverse --check "$patch" 2>/dev/null; then
        echo "already applied: $name"
        return
    fi

    if git -C "$submodule" apply "$patch" 2>/dev/null; then
        echo "applied: $name"
        return
    fi

    # Line endings differing between the patch and the checkout are the usual
    # reason a byte-exact match fails; the change itself still applies
    if git -C "$submodule" apply --ignore-whitespace "$patch" 2>/dev/null; then
        echo "applied (ignoring whitespace): $name"
        return
    fi

    echo "FAILED to apply: $name" >&2
    echo "  submodule $1 at $(git -C "$submodule" rev-parse HEAD)" >&2
    echo "  --- git apply -v ---" >&2
    git -C "$submodule" apply -v "$patch" >&2 || true
    echo "  if upstream already fixed this, delete the patch file" >&2
    exit 1
}

# Add new ones as:  apply <submodule> <patch-file>

# Upstream 32.59 made innertube the primary format-info provider. Those streams are
# SABR, and their caption urls answer with an empty body, so subtitles never decode.
# Puts the legacy provider back in front, with innertube still used as the fallback.
# Disabled: MediaServiceCore 7c2451ea went legacy-first upstream (mTryInnertubeFirst = false),
# so the patch no longer applies. Kept in case upstream flips the order back.
# apply MediaServiceCore mediaservicecore-legacy-format-info-first.patch

# The sign-in screen polls for the token every 3 s while the user enters the code in the
# browser. A single network error (no data for the app while it's in the background, a
# Wi-Fi/mobile switch) ended the sign-in with an UnknownHostException in place of the code.
# Keeps polling through network errors; the device code stays valid meanwhile.
apply MediaServiceCore mediaservicecore-signin-survives-network-drop.patch

# Upstream accepts live streams that come only over SABR since 66032e87 ("almost stable").
# The server sends SABR no media during a channel's ad breaks, so the player hangs there
# (Sky News, 2026-12-21). Asks the other clients for regular formats first; SABR is kept
# for when none has them. Upstream 33.07 falls back to regular formats itself, but only for
# streams with rewind turned off. The patch carries its own test (LivePrefersRegularFormatsTest).
apply MediaServiceCore mediaservicecore-live-prefers-regular-formats.patch
