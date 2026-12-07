#!/usr/bin/env bash
# tiny emulator driver: ui.sh tap X Y | swipe X1 Y1 X2 Y2 [ms] | shot NAME | key CODE | text STR | back
export MSYS_NO_PATHCONV=1
ADB=/e/Android/sdk/platform-tools/adb.exe
case "$1" in
  tap) $ADB shell input tap $2 $3 ;;
  long) $ADB shell input swipe $2 $3 $2 $3 ${4:-700} ;;
  swipe) $ADB shell input swipe $2 $3 $4 $5 ${6:-300} ;;
  key) $ADB shell input keyevent $2 ;;
  back) $ADB shell input keyevent 4 ;;
  text) $ADB shell input text "$2" ;;
  shot) $ADB exec-out screencap -p > /e/Work/pro-gallery/shots/_raw.png; python -I -c "
from PIL import Image
im=Image.open('E:/Work/pro-gallery/shots/_raw.png'); im=im.resize((im.width//${3:-2}, im.height//${3:-2})); im.save('E:/Work/pro-gallery/shots/$2.png')" ;;
  log) $ADB logcat -d | grep -E 'AndroidRuntime|FATAL EXCEPTION' -A8 | tail -${2:-30} ;;
esac
