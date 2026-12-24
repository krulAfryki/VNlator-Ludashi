#!/bin/bash
# labns/run NAME command...   runs command with a private copy-on-write view of /opt/vnlab (Wine installs, builds, prefixes).
# State of NAME persists in /opt/labns/ns/NAME between calls. One call at a time per NAME; for more, use names NAME-2 etc.
# Compiles go through ccache (shared by all agents), so a rebuild of files another agent already compiled is quick.
set -e
n="$1"; shift; d=/opt/labns/ns/$n; mkdir -p "$d/up" "$d/work"
export CCACHE_DIR=/opt/ccache PATH="/usr/lib/ccache:$PATH" VNLAB_JOBS="${VNLAB_JOBS:-2}"
exec unshare -m bash -c 'exec 8>"$0/lock"; flock -w 600 8 || { echo "namespace busy: use another NAME" >&2; exit 1; }
mount -t overlay overlay -o lowerdir=/opt/vnlab,upperdir="$0/up",workdir="$0/work" /opt/vnlab || exit 1; cd "$1"; shift; "$@"; r=$?; exit $r' "$d" "$PWD" "$@"
