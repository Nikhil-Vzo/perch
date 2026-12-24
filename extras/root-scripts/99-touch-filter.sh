#!/system/bin/sh
# Auto-start dead-zone touch filter (blocks faulty Y < 205 px strip)
# Uses pidof kill + settle wait after boot so EventHub never dual-registers event3.
(
  sleep 12
  for i in 1 2 3 4 5 6; do
    [ -e /dev/input/event2 ] && [ -e /dev/uinput ] && break
    sleep 2
  done
  old=$(pidof touch_filter 2>/dev/null)
  if [ -n "$old" ]; then
    kill $old 2>/dev/null
    sleep 0.8
  fi
  nohup /data/adb/touch_filter /dev/input/event2 205 0 720 > /data/local/tmp/touch_filter.log 2>&1 < /dev/null &
) &
