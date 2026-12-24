#!/system/bin/sh
# 97-perch-perf.sh — Safe, reversible MT6765 (Realme C2 RMX1941) runtime tuning
# DRAFT ONLY: Do NOT install into /data/adb/service.d/ until verified.
#
# Usage:
#   sh 97-perch-perf.sh [apply]    # Boot-safe background apply (saves originals once)
#   sh 97-perch-perf.sh rollback   # Restore exact saved originals (or stock defaults)
#   sh 97-perch-perf.sh status     # Print current values and disable flag state
#
# Disable persistently without deleting:
#   touch /data/adb/perch-perf.disable
#
# Safety guarantees:
# - Never disables PPM thermal/DLPT/power-throttling policies.
# - Never pins GPU clock (custom_boost_gpu_freq=1 pinned idle PowerVR GE8320 at 500 MHz).
# - Never modifies /system, stune, cpuset, LMK, oom_score_adj (owned by 98-perch-guard.sh),
#   touch_filter / 99-touch-filter.sh, or wm overscan.

DISABLE_FLAG="/data/adb/perch-perf.disable"
ORIG_FILE="/data/adb/perch-perf.orig"

P0_DOWN="/sys/devices/system/cpu/cpufreq/policy0/sched/down_throttle_nsec"
P4_DOWN="/sys/devices/system/cpu/cpufreq/policy4/sched/down_throttle_nsec"
MMC_SCHED="/sys/block/mmcblk0/queue/scheduler"
MMC_IOSTATS="/sys/block/mmcblk0/queue/iostats"
VM_SWAPPINESS="/proc/sys/vm/swappiness"
VM_VFS="/proc/sys/vm/vfs_cache_pressure"

read_sched() {
  if [ -r "$MMC_SCHED" ]; then
    sed -n 's/.*\[\([^]]*\)\].*/\1/p' "$MMC_SCHED"
  fi
}

write_if_writable() {
  path="$1"
  val="$2"
  if [ -n "$val" ] && [ -w "$path" ]; then
    echo "$val" > "$path" 2>/dev/null || true
  fi
}

save_originals() {
  [ -f "$ORIG_FILE" ] && return 0
  umask 077
  {
    echo "ORIG_P0_DOWN=$(cat "$P0_DOWN" 2>/dev/null)"
    echo "ORIG_P4_DOWN=$(cat "$P4_DOWN" 2>/dev/null)"
    echo "ORIG_SCHED=$(read_sched)"
    echo "ORIG_IOSTATS=$(cat "$MMC_IOSTATS" 2>/dev/null)"
    echo "ORIG_SWAPPINESS=$(cat "$VM_SWAPPINESS" 2>/dev/null)"
    echo "ORIG_VFS=$(cat "$VM_VFS" 2>/dev/null)"
  } > "$ORIG_FILE" 2>/dev/null || true
}

read_orig_val() {
  key="$1"
  [ -r "$ORIG_FILE" ] || return 1
  while IFS='=' read -r k v; do
    if [ "$k" = "$key" ]; then
      printf '%s\n' "$v"
      return 0
    fi
  done < "$ORIG_FILE"
  return 1
}

is_uint() {
  case "$1" in
    ''|*[!0-9]*) return 1 ;;
    *) return 0 ;;
  esac
}

is_sched() {
  case "$1" in
    noop|deadline|cfq) return 0 ;;
    *) return 1 ;;
  esac
}

apply_tweaks() {
  if [ -f "$DISABLE_FLAG" ]; then
    return 0
  fi
  save_originals

  # Hold schedplus frequency across 16.725 ms vsync frame gaps (up_throttle_nsec stays 0)
  write_if_writable "$P0_DOWN" "20000000"
  write_if_writable "$P4_DOWN" "20000000"

  # Lighter eMMC flash I/O scheduler (avoids HDD cfq overhead while preventing starvation)
  write_if_writable "$MMC_SCHED" "deadline"
  write_if_writable "$MMC_IOSTATS" "0"

  # Balanced zram swap-out & inode/dentry retention for 1.8 GiB RAM + lz4 zram
  write_if_writable "$VM_SWAPPINESS" "100"
  write_if_writable "$VM_VFS" "80"
}

rollback_tweaks() {
  # Stock measured RMX1941 defaults as fallback if ORIG_FILE is absent or malformed
  ORIG_P0_DOWN="4000000"
  ORIG_P4_DOWN="4000000"
  ORIG_SCHED="cfq"
  ORIG_IOSTATS="1"
  ORIG_SWAPPINESS="160"
  ORIG_VFS="100"
  if [ -r "$ORIG_FILE" ]; then
    v=$(read_orig_val "ORIG_P0_DOWN") && is_uint "$v" && ORIG_P0_DOWN="$v"
    v=$(read_orig_val "ORIG_P4_DOWN") && is_uint "$v" && ORIG_P4_DOWN="$v"
    v=$(read_orig_val "ORIG_SCHED") && is_sched "$v" && ORIG_SCHED="$v"
    v=$(read_orig_val "ORIG_IOSTATS") && is_uint "$v" && ORIG_IOSTATS="$v"
    v=$(read_orig_val "ORIG_SWAPPINESS") && is_uint "$v" && ORIG_SWAPPINESS="$v"
    v=$(read_orig_val "ORIG_VFS") && is_uint "$v" && ORIG_VFS="$v"
  fi
  write_if_writable "$P0_DOWN" "$ORIG_P0_DOWN"
  write_if_writable "$P4_DOWN" "$ORIG_P4_DOWN"
  write_if_writable "$MMC_SCHED" "$ORIG_SCHED"
  write_if_writable "$MMC_IOSTATS" "$ORIG_IOSTATS"
  write_if_writable "$VM_SWAPPINESS" "$ORIG_SWAPPINESS"
  write_if_writable "$VM_VFS" "$ORIG_VFS"
}

print_status() {
  if [ -f "$DISABLE_FLAG" ]; then
    echo "state=disabled ($DISABLE_FLAG present)"
  else
    echo "state=enabled"
  fi
  [ -f "$ORIG_FILE" ] && echo "orig_saved=$ORIG_FILE" || echo "orig_saved=none"
  echo "policy0_down_throttle_nsec=$(cat "$P0_DOWN" 2>/dev/null)"
  echo "policy4_down_throttle_nsec=$(cat "$P4_DOWN" 2>/dev/null)"
  echo "mmcblk0_scheduler=$(cat "$MMC_SCHED" 2>/dev/null)"
  echo "mmcblk0_iostats=$(cat "$MMC_IOSTATS" 2>/dev/null)"
  echo "vm_swappiness=$(cat "$VM_SWAPPINESS" 2>/dev/null)"
  echo "vm_vfs_cache_pressure=$(cat "$VM_VFS" 2>/dev/null)"
}

case "${1:-apply}" in
  rollback|--rollback)
    rollback_tweaks
    ;;
  status|--status)
    print_status
    ;;
  apply|--apply)
    if [ "$(getprop sys.boot_completed)" != "1" ]; then
      (
        while [ "$(getprop sys.boot_completed)" != "1" ]; do
          sleep 3
        done
        sleep 15
        apply_tweaks
      ) >/dev/null 2>&1 </dev/null &
    else
      apply_tweaks
    fi
    ;;
  *)
    echo "Usage: $0 [apply|rollback|status]"
    exit 1
    ;;
esac
