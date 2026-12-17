#!/usr/bin/env bash
set -euo pipefail
tv=${1:?用法 bash echosub-tv.sh 电视IP:5555 enable或disable}
action=${2:-enable}
pkg=io.github.njjnjjnjj.echosub.tv
cls=com.gtaviradio.subtitles.tv
service="$pkg/$cls.TvAccessibilityService"
shell() { adb -s "$tv" shell "$@" | tr -d '\r'; }
read_services() { shell settings --user 0 get secure enabled_accessibility_services; }

case "$action" in
  enable)
    shell pm path "$pkg" | grep '^package:'
    shell am start --user 0 -n "$pkg/$cls.TvSubtitleActivity"
    ;;
  disable) ;;
  *) echo '仅支持 enable 或 disable' >&2; exit 2 ;;
esac

original=$(read_services)
echo "原服务列表 $original"
updated=
if [[ "$original" != null && -n "$original" ]]; then
  IFS=: read -ra services <<< "$original"
  for item in "${services[@]}"; do
    [[ "$item" =~ ^[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$ ]] || { echo '服务列表格式异常，未修改'; exit 1; }
    [[ "$item" == "$service" || "$item" == "$pkg/.TvAccessibilityService" ]] && continue
    updated="${updated:+$updated:}$item"
  done
fi
if [[ "$action" == enable ]]; then
  updated="${updated:+$updated:}$service"
fi
[[ "$(read_services)" == "$original" ]] || { echo '配置发生变化，请重试'; exit 1; }
if [[ -n "$updated" ]]; then
  shell settings --user 0 put secure enabled_accessibility_services "'$updated'"
elif [[ "$original" != null && -n "$original" ]]; then
  shell settings --user 0 delete secure enabled_accessibility_services
fi
if [[ "$action" == enable && "$(shell settings --user 0 get secure accessibility_enabled)" != 1 ]]; then
  shell settings --user 0 put secure accessibility_enabled 1
fi
sleep 2
result=$(read_services)
echo "当前服务列表 $result"
if [[ "$action" == enable ]]; then
  [[ ":$result:" == *":$service:"* || ":$result:" == *":$pkg/.TvAccessibilityService:"* ]] || { echo '未能写入服务配置'; exit 1; }
  echo '请确认首页右上角显示「已连接」，然后手动启动测试。'
fi
