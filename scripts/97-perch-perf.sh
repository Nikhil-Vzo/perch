#!/system/bin/sh
# 97-perch-perf.sh — Perch 3.9.5 MT6765 (Realme C2 RMX1941) Per-App CPU + GPU Profile
#
# Usage:
#   sh 97-perch-perf.sh [apply]    # Boot-safe apply + dynamic CPU/GPU profile daemon
#   sh 97-perch-perf.sh rollback   # Stop daemon & restore exact saved originals
#   sh 97-perch-perf.sh status     # Print active profile, Perch affinity, GPU & CPU values
#
# Disable persistently without deleting:
#   touch /data/adb/perch-perf.disable
#
# Safety guarantees:
# - Never disables PPM thermal, DLPT, or power-throttling policies.
# - Never hard-locks PowerVR GE8320 at 650 MHz (uses dynamic 500 MHz boost only when Perch 3D is active).
# - Never modifies /system, stune, cpuset, LMK, oom_score_adj, touch_filter, or wm overscan.

PKG="local.c2.perch"
DISABLE_FLAG="/data/adb/perch-perf.disable"
ORIG_FILE="/data/adb/perch-perf.orig"
PID_FILE="/data/local/tmp/perch_perf.pid"
LOG_FILE="/data/local/tmp/perch_perf.log"

P0_DOWN="/sys/devices/system/cpu/cpufreq/policy0/sched/down_throttle_nsec"
P4_DOWN="/sys/devices/system/cpu/cpufreq/policy4/sched/down_throttle_nsec"
MMC_SCHED="/sys/block/mmcblk0/queue/scheduler"
MMC_IOSTATS="/sys/block/mmcblk0/queue/iostats"
VM_SWAPPINESS="/proc/sys/vm/swappiness"
VM_VFS="/proc/sys/vm/vfs_cache_pressure"

GED_BOOST_FREQ="/sys/module/ged/parameters/gpu_cust_boost_freq"
GED_BOOST_EN="/sys/module/ged/parameters/boost_gpu_enable"
GED_SMART="/sys/module/ged/parameters/ged_smart_boost"
GED_TB_MARGIN="/sys/module/ged/parameters/gx_tb_dvfs_margin"
GED_TOP_PID="/sys/module/ged/parameters/gx_top_app_pid"
EAS_MIGRATE="/proc/perfmgr/boost_ctrl/eas_ctrl/m_sched_migrate_cost_n"
FPSGO_RENDER="/sys/kernel/debug/fpsgo/common/render_info"
BL_PATH="/sys/class/leds/lcd-backlight/brightness"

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
  if [ -f "$ORIG_FILE" ] && grep -q '^ORIG_GED_BOOST_FREQ=' "$ORIG_FILE" 2>/dev/null; then
    return 0
  fi
  umask 077
  {
    echo "ORIG_P0_DOWN=$(cat "$P0_DOWN" 2>/dev/null)"
    echo "ORIG_P4_DOWN=$(cat "$P4_DOWN" 2>/dev/null)"
    echo "ORIG_SCHED=$(read_sched)"
    echo "ORIG_IOSTATS=$(cat "$MMC_IOSTATS" 2>/dev/null)"
    echo "ORIG_SWAPPINESS=$(cat "$VM_SWAPPINESS" 2>/dev/null)"
    echo "ORIG_VFS=$(cat "$VM_VFS" 2>/dev/null)"
    echo "ORIG_GED_BOOST_FREQ=$(cat "$GED_BOOST_FREQ" 2>/dev/null)"
    echo "ORIG_GED_BOOST_EN=$(cat "$GED_BOOST_EN" 2>/dev/null)"
    echo "ORIG_GED_SMART=$(cat "$GED_SMART" 2>/dev/null)"
    echo "ORIG_GED_TB_MARGIN=$(cat "$GED_TB_MARGIN" 2>/dev/null)"
    echo "ORIG_EAS_MIGRATE=$(cat "$EAS_MIGRATE" 2>/dev/null)"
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

log_msg() {
  echo "$(date +%s) $*" >> "$LOG_FILE" 2>/dev/null
  n=$(wc -l < "$LOG_FILE" 2>/dev/null)
  if [ -n "$n" ] && [ "$n" -gt 120 ]; then
    tail -n 80 "$LOG_FILE" > "$LOG_FILE.tmp" 2>/dev/null && mv "$LOG_FILE.tmp" "$LOG_FILE" 2>/dev/null
  fi
}

apply_base_tweaks() {
  [ -f "$DISABLE_FLAG" ] && return 0
  save_originals

  # Hold schedplus frequency across 16.7 ms vsync gaps (up_throttle_nsec stays 0)
  write_if_writable "$P0_DOWN" "20000000"
  write_if_writable "$P4_DOWN" "20000000"

  # Lighter eMMC scheduler for asset/prefs reads
  write_if_writable "$MMC_SCHED" "deadline"
  write_if_writable "$MMC_IOSTATS" "0"

  # Balanced zram swap-out & inode retention for 1.8 GiB RAM + lz4 zram
  write_if_writable "$VM_SWAPPINESS" "100"
  write_if_writable "$VM_VFS" "80"

  # Slightly stickier L1/L2 cache affinity (500 us migrate cost vs 200 us)
  write_if_writable "$EAS_MIGRATE" "500000"
}

ensure_aot_speed() {
  [ -f "$DISABLE_FLAG" ] && return 0
  if ! dumpsys package "$PKG" 2>/dev/null | grep -q 'status=speed '; then
    cmd package compile -m speed -f "$PKG" >/dev/null 2>&1 && log_msg "aot=speed compiled"
  fi
}

set_gpu_profile() {
  mode="$1"
  if [ "$mode" = "active" ]; then
    # Separate dynamic PowerVR GE8320 profile while Perch 3D is actively rendering
    write_if_writable "$GED_BOOST_FREQ" "500000"
    write_if_writable "$GED_BOOST_EN" "1"
    write_if_writable "$GED_SMART" "1"
    write_if_writable "$GED_TB_MARGIN" "15"
  else
    # Balanced idle profile (allows PowerVR to drop cleanly to 400 MHz / 293 mW)
    write_if_writable "$GED_BOOST_FREQ" "400000"
    write_if_writable "$GED_BOOST_EN" "0"
    write_if_writable "$GED_SMART" "0"
    write_if_writable "$GED_TB_MARGIN" "30"
  fi
}

pin_perch_threads() {
  pid="$1"
  [ -z "$pid" ] && return 0
  [ ! -d "/proc/$pid/task" ] && return 0
  for tdir in /proc/"$pid"/task/*; do
    tid="${tdir##*/}"
    [ -r "$tdir/comm" ] || continue
    name=$(cat "$tdir/comm" 2>/dev/null)
    case "$name" in
      PerchHomeGL|PerchStripGL|PerchKbdGL|PerchFlyGL|RenderThread)
        # Fast 2.001 GHz cluster (cpu0-3); GlHost/HWUI already set nice -8 natively
        taskset -p 0f "$tid" >/dev/null 2>&1 || true
        cur_ni=$(awk '{print $19}' "$tdir/stat" 2>/dev/null)
        case "$cur_ni" in
          ''|*[!0-9-]*) ;;
          *)
            if [ "$cur_ni" -gt -8 ]; then
              renice -n $(( -8 - cur_ni )) -p "$tid" >/dev/null 2>&1 || true
            elif [ "$cur_ni" -lt -8 ]; then
              renice -n $(( -8 - cur_ni )) -p "$tid" >/dev/null 2>&1 || true
            fi
            ;;
        esac
        ;;
      local.c2.perch)
        if [ "$tid" = "$pid" ]; then
          # Main UI thread on fast 2.001 GHz cluster
          taskset -p 0f "$tid" >/dev/null 2>&1 || true
        fi
        ;;
      HeapTaskDaemon|FinalizerDaemon|FinalizerWatchd|ReferenceQueueD|"Profile Saver"|"Jit thread pool"|PerchWatch|PerchThreat|PerchPreload|queued-work-loo|hwuiTask1)
        # Keep GC/background/preload daemons on little 1.500 GHz cluster (cpu4-7)
        taskset -p f0 "$tid" >/dev/null 2>&1 || true
        ;;
    esac
  done
}

stop_daemon() {
  if [ -f "$PID_FILE" ]; then
    old=$(cat "$PID_FILE" 2>/dev/null)
    if is_uint "$old" && [ "$old" != "$$" ]; then
      kill "$old" 2>/dev/null || true
    fi
    rm -f "$PID_FILE" 2>/dev/null || true
  fi
}

run_profile_daemon() {
  stop_daemon
  echo "$$" > "$PID_FILE" 2>/dev/null || true
  last_gpu_mode=""
  last_pid=""
  loop_n=0

  while true; do
    if [ -f "$DISABLE_FLAG" ]; then
      set_gpu_profile "idle"
      rm -f "$PID_FILE" 2>/dev/null || true
      exit 0
    fi

    pid=$(pidof "$PKG" 2>/dev/null | awk '{print $1}')
    if [ -n "$pid" ]; then
      if [ "$pid" != "$last_pid" ] || [ $((loop_n % 3)) -eq 0 ]; then
        pin_perch_threads "$pid"
        last_pid="$pid"
      fi
    fi

    bl=0
    [ -r "$BL_PATH" ] && bl=$(cat "$BL_PATH" 2>/dev/null)
    want_gpu="idle"
    if is_uint "$bl" && [ "$bl" -gt 0 ] && [ -n "$pid" ]; then
      top_pid=$(cat "$GED_TOP_PID" 2>/dev/null)
      if [ "$top_pid" = "$pid" ]; then
        want_gpu="active"
      elif [ -r "$FPSGO_RENDER" ] && grep -q " $pid " "$FPSGO_RENDER" 2>/dev/null; then
        want_gpu="active"
      fi
    fi

    if [ "$want_gpu" != "$last_gpu_mode" ]; then
      set_gpu_profile "$want_gpu"
      log_msg "gpu_profile=$want_gpu pid=$pid bl=$bl"
      last_gpu_mode="$want_gpu"
    fi

    loop_n=$((loop_n + 1))
    sleep 4
  done
}

rollback_tweaks() {
  stop_daemon
  ORIG_P0_DOWN="4000000"
  ORIG_P4_DOWN="4000000"
  ORIG_SCHED="cfq"
  ORIG_IOSTATS="1"
  ORIG_SWAPPINESS="160"
  ORIG_VFS="100"
  ORIG_GED_BOOST_FREQ="400000"
  ORIG_GED_BOOST_EN="0"
  ORIG_GED_SMART="0"
  ORIG_GED_TB_MARGIN="30"
  ORIG_EAS_MIGRATE="200000"
  if [ -r "$ORIG_FILE" ]; then
    v=$(read_orig_val "ORIG_P0_DOWN") && is_uint "$v" && ORIG_P0_DOWN="$v"
    v=$(read_orig_val "ORIG_P4_DOWN") && is_uint "$v" && ORIG_P4_DOWN="$v"
    v=$(read_orig_val "ORIG_SCHED") && is_sched "$v" && ORIG_SCHED="$v"
    v=$(read_orig_val "ORIG_IOSTATS") && is_uint "$v" && ORIG_IOSTATS="$v"
    v=$(read_orig_val "ORIG_SWAPPINESS") && is_uint "$v" && ORIG_SWAPPINESS="$v"
    v=$(read_orig_val "ORIG_VFS") && is_uint "$v" && ORIG_VFS="$v"
    v=$(read_orig_val "ORIG_GED_BOOST_FREQ") && is_uint "$v" && ORIG_GED_BOOST_FREQ="$v"
    v=$(read_orig_val "ORIG_GED_BOOST_EN") && is_uint "$v" && ORIG_GED_BOOST_EN="$v"
    v=$(read_orig_val "ORIG_GED_SMART") && is_uint "$v" && ORIG_GED_SMART="$v"
    v=$(read_orig_val "ORIG_GED_TB_MARGIN") && is_uint "$v" && ORIG_GED_TB_MARGIN="$v"
    v=$(read_orig_val "ORIG_EAS_MIGRATE") && is_uint "$v" && ORIG_EAS_MIGRATE="$v"
  fi
  write_if_writable "$P0_DOWN" "$ORIG_P0_DOWN"
  write_if_writable "$P4_DOWN" "$ORIG_P4_DOWN"
  write_if_writable "$MMC_SCHED" "$ORIG_SCHED"
  write_if_writable "$MMC_IOSTATS" "$ORIG_IOSTATS"
  write_if_writable "$VM_SWAPPINESS" "$ORIG_SWAPPINESS"
  write_if_writable "$VM_VFS" "$ORIG_VFS"
  write_if_writable "$GED_BOOST_FREQ" "$ORIG_GED_BOOST_FREQ"
  write_if_writable "$GED_BOOST_EN" "$ORIG_GED_BOOST_EN"
  write_if_writable "$GED_SMART" "$ORIG_GED_SMART"
  write_if_writable "$GED_TB_MARGIN" "$ORIG_GED_TB_MARGIN"
  write_if_writable "$EAS_MIGRATE" "$ORIG_EAS_MIGRATE"
  # Restore default 0-7 affinity for Perch threads if running
  pid=$(pidof "$PKG" 2>/dev/null | awk '{print $1}')
  if [ -n "$pid" ] && [ -d "/proc/$pid/task" ]; then
    for tdir in /proc/"$pid"/task/*; do
      taskset -p ff "${tdir##*/}" >/dev/null 2>&1 || true
    done
  fi
}

print_status() {
  if [ -f "$DISABLE_FLAG" ]; then
    echo "state=disabled ($DISABLE_FLAG present)"
  else
    echo "state=enabled"
  fi
  [ -f "$ORIG_FILE" ] && echo "orig_saved=$ORIG_FILE" || echo "orig_saved=none"
  [ -f "$PID_FILE" ] && echo "daemon_pid=$(cat "$PID_FILE" 2>/dev/null)" || echo "daemon_pid=none"
  echo "policy0_down_throttle_nsec=$(cat "$P0_DOWN" 2>/dev/null)"
  echo "policy4_down_throttle_nsec=$(cat "$P4_DOWN" 2>/dev/null)"
  echo "mmcblk0_scheduler=$(cat "$MMC_SCHED" 2>/dev/null)"
  echo "mmcblk0_iostats=$(cat "$MMC_IOSTATS" 2>/dev/null)"
  echo "vm_swappiness=$(cat "$VM_SWAPPINESS" 2>/dev/null)"
  echo "vm_vfs_cache_pressure=$(cat "$VM_VFS" 2>/dev/null)"
  echo "m_sched_migrate_cost_n=$(cat "$EAS_MIGRATE" 2>/dev/null)"
  echo "gpu_cust_boost_freq=$(cat "$GED_BOOST_FREQ" 2>/dev/null)"
  echo "boost_gpu_enable=$(cat "$GED_BOOST_EN" 2>/dev/null)"
  echo "ged_smart_boost=$(cat "$GED_SMART" 2>/dev/null)"
  echo "gx_tb_dvfs_margin=$(cat "$GED_TB_MARGIN" 2>/dev/null)"
  echo "dexopt=$(dumpsys package "$PKG" 2>/dev/null | grep 'status=' | head -n 1)"
  pid=$(pidof "$PKG" 2>/dev/null | awk '{print $1}')
  if [ -n "$pid" ] && [ -d "/proc/$pid/task" ]; then
    echo "--- Perch threads (pid=$pid) ---"
    for tdir in /proc/"$pid"/task/*; do
      tid="${tdir##*/}"
      name=$(cat "$tdir/comm" 2>/dev/null)
      cpus=$(grep Cpus_allowed_list "$tdir/status" 2>/dev/null | awk '{print $2}')
      ni=$(awk '{print $19}' "$tdir/stat" 2>/dev/null)
      echo "  $tid ($name): cpus=$cpus ni=$ni"
    done
  fi
  [ -f "$LOG_FILE" ] && echo "--- log tail ---" && tail -n 8 "$LOG_FILE" 2>/dev/null
}

case "${1:-apply}" in
  rollback|--rollback)
    rollback_tweaks
    ;;
  status|--status)
    print_status
    ;;
  daemon)
    run_profile_daemon
    ;;
  apply|--apply)
    if [ "$(getprop sys.boot_completed)" != "1" ]; then
      (
        while [ "$(getprop sys.boot_completed)" != "1" ]; do
          sleep 3
        done
        sleep 15
        apply_base_tweaks
        ensure_aot_speed
        run_profile_daemon
      ) >/dev/null 2>&1 </dev/null &
    else
      apply_base_tweaks
      ensure_aot_speed
      nohup sh "$0" daemon >/dev/null 2>&1 </dev/null &
    fi
    ;;
  *)
    echo "Usage: $0 [apply|rollback|status]"
    exit 1
    ;;
esac
