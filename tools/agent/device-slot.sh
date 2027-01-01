#!/data/data/com.termux/files/usr/bin/bash
# Single-device / single-VN slot lock for VNlator batches.
# Only one visual novel may run on the owner's phone at a time. Agents must acquire this slot
# before scheduling/starting a device batch and release it afterwards.
# Usage:
#   bash tools/agent/device-slot.sh status
#   bash tools/agent/device-slot.sh acquire "<batch label>"
#   bash tools/agent/device-slot.sh release
set -u

LOCK="${VNLATOR_DEVICE_LOCK:-${TMPDIR:-/tmp}/vnlator-device-slot.lock}"
case "$LOCK" in
  ""|"/"|"."|"..") echo "Refusing unsafe lock path: '$LOCK'" >&2; exit 2 ;;
esac

cmd="${1:-status}"
[ $# -gt 0 ] && shift

case "$cmd" in
  status)
    if [ -d "$LOCK" ]; then
      echo "LOCKED: $LOCK"
      [ -f "$LOCK/owner" ] && cat "$LOCK/owner"
      exit 0
    else
      echo "UNLOCKED: $LOCK"
      exit 0
    fi
    ;;
  acquire)
    label="${1:-unnamed-batch}"
    mkdir -p "$(dirname "$LOCK")" || exit 1
    if mkdir "$LOCK" 2>/dev/null; then
      {
        echo "batch=$label"
        echo "acquired=$(date -u +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date)"
        echo "user=${USER:-$(id -un 2>/dev/null || echo unknown)}"
        echo "pid=$$"
      } > "$LOCK/owner"
      echo "ACQUIRED: $label"
      exit 0
    else
      echo "BUSY: device slot is already held:"
      [ -f "$LOCK/owner" ] && cat "$LOCK/owner"
      echo "Wait for the current batch to finish and release the slot."
      exit 1
    fi
    ;;
  release)
    if [ -d "$LOCK" ]; then
      rm -rf -- "$LOCK"
      echo "RELEASED"
    else
      echo "ALREADY UNLOCKED"
    fi
    exit 0
    ;;
  *)
    echo "usage: $0 status | acquire <label> | release" >&2
    exit 2
    ;;
esac
