#!/system/bin/sh
# Perch 3.2 boot auto-start, keep-alive and kill/force-stop watchdog.
# Respects the in-app Pause button (enabled="false" in perch.xml).
#
# Threat detection note: Android's ActivityManager routinely rewrites
# /proc/<pid>/oom_score_adj as the app moves between foreground/background, so
# OOM-adj drift is NOT treated as a kill attempt. A real kill / force-stop / OOM
# death is detected by watching the Stage service + process PID disappear or
# change between loops (and by a sticky restart changing PID).
(
  PKG="local.c2.perch"
  PREFS="/data/user/0/$PKG/shared_prefs/perch.xml"
  CACHE="/data/user/0/$PKG/cache"
  STATE="/data/local/tmp/perch_guard_state"
  LOG="/data/local/tmp/perch_guard.log"
  log() { echo "$(date +%s) $*" >> "$LOG" 2>/dev/null; }
  trim_log() {
    n=$(wc -l < "$LOG" 2>/dev/null)
    if [ -n "$n" ] && [ "$n" -gt 300 ]; then
      tail -n 200 "$LOG" > "$LOG.tmp" 2>/dev/null && mv "$LOG.tmp" "$LOG" 2>/dev/null
    fi
  }
  stage_running() {
    dumpsys activity services "$PKG" 2>/dev/null | grep -qF "$PKG/.Main\$Stage"
  }
  current_pid() {
    pidof "$PKG" 2>/dev/null | awk '{print $1}'
  }
  boot_id() {
    cat /proc/sys/kernel/random/boot_id 2>/dev/null
  }
  signal_threat() {
    kind="$1"; app="$2"
    if [ ! -d "$CACHE" ]; then mkdir -p "$CACHE" 2>/dev/null; fi
    uid=$(stat -c %u "$CACHE" 2>/dev/null)
    gid=$(stat -c %g "$CACHE" 2>/dev/null)
    if [ -z "$uid" ]; then
      uid=$(dumpsys package "$PKG" 2>/dev/null | sed -n 's/.*userId=\([0-9]*\).*/\1/p' | head -n 1)
      gid="$uid"
      [ -n "$uid" ] && chown "$uid:$gid" "$CACHE" 2>/dev/null
    fi
    echo "$kind|$app" > "$CACHE/guard_threat" 2>/dev/null
    [ -n "$uid" ] && chown "$uid:$gid" "$CACHE/guard_threat" 2>/dev/null
    chmod 660 "$CACHE/guard_threat" 2>/dev/null
    am broadcast -a local.c2.perch.THREAT --es kind "$kind" --es app "$app" -p "$PKG" >/dev/null 2>&1
  }

  # Wait for Android boot to settle
  while [ "$(getprop sys.boot_completed)" != "1" ]; do
    sleep 3
  done
  sleep 6

  # Re-apply Doze / standby / appops exemptions after every boot
  dumpsys deviceidle whitelist "+$PKG" >/dev/null 2>&1
  am set-standby-bucket "$PKG" active >/dev/null 2>&1
  for op in RUN_IN_BACKGROUND RUN_ANY_IN_BACKGROUND WAKE_LOCK SYSTEM_ALERT_WINDOW GET_USAGE_STATS START_FOREGROUND; do
    cmd appops set "$PKG" "$op" allow >/dev/null 2>&1
  done

  while true; do
    # Respect intentional Pause (enabled="false" in perch.xml)
    if [ -f "$PREFS" ] && grep -q 'name="enabled" value="false"' "$PREFS"; then
      rm -f "$STATE" 2>/dev/null
      sleep 20
      continue
    fi

    # Only auto-start when the user has enabled Perch before (enabled="true").
    enabled=0
    if [ -f "$PREFS" ] && grep -q 'name="enabled" value="true"' "$PREFS"; then
      enabled=1
    fi

    if [ "$enabled" = "1" ]; then
      stage=0
      if stage_running; then stage=1; fi
      pid=$(current_pid)
      boot=$(boot_id)

      prev_boot=""; prev_pid=""; prev_stage="0"
      if [ -f "$STATE" ]; then
        IFS='|' read -r prev_boot prev_pid prev_stage < "$STATE" 2>/dev/null
      fi

      # Same boot, we previously had Stage, and now Stage is gone OR the process
      # PID changed (sticky restart after an OOM kill / force-stop / crash).
      if [ "$prev_boot" = "$boot" ] && [ "$prev_stage" = "1" ] && [ -n "$boot" ]; then
        if [ "$stage" != "1" ] || [ -z "$pid" ] || { [ -n "$prev_pid" ] && [ "$pid" != "$prev_pid" ]; }; then
          log "stage_died prev_pid=$prev_pid pid=$pid stage=$stage"
          signal_threat kill ""
        fi
      fi

      if [ "$stage" != "1" ]; then
        am start-foreground-service -n "$PKG/.Main\$Stage" >/dev/null 2>&1
        sleep 3
        if ! stage_running; then
          # Force-stopped package: foreground service start is blocked until the app is un-stopped.
          am start -n "$PKG/.Main" >/dev/null 2>&1
          sleep 3
        fi
        if stage_running; then log "stage_started"; fi
      fi

      # Persist current snapshot for next loop (after our own start, so it never self-triggers).
      stage=0
      if stage_running; then stage=1; fi
      pid=$(current_pid)
      echo "$boot|$pid|$stage" > "$STATE" 2>/dev/null
    else
      rm -f "$STATE" 2>/dev/null
    fi

    trim_log
    sleep 15
  done
) >/dev/null 2>&1 </dev/null &
