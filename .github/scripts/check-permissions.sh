#!/usr/bin/env bash
# 检查打出来的 APK 只申请了计划内的权限。
# 依赖库会通过清单合并悄悄带进权限（比如 ML Kit 可能带进 INTERNET），所以检查最终 APK，不看源码里的清单。
# 要加新权限：先和用户确认，再把它加进下面的白名单。
set -euo pipefail

ALLOWED=(
  android.permission.POST_NOTIFICATIONS        # 确认通知
  android.permission.RECEIVE_BOOT_COMPLETED    # 开机后重新连接通知监听
  android.permission.INTERNET                  # 取汇率（api.frankfurter.dev，用户 2026-12 同意，设置里可关）；检测更新（GitHub，用户 2026-12-31 同意）
  android.permission.REQUEST_INSTALL_PACKAGES  # 检测更新后调起系统安装界面，用户 2026-12-31 同意
  app.veksel.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION  # AndroidX 自动加的、只给本 app 用的签名权限
)

apk=$(find app/build/outputs/apk/release -name '*.apk' | head -n 1)
if [ -z "$apk" ]; then echo "::error::找不到 release APK"; exit 1; fi

aapt2=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -n 1)aapt2
used=$("$aapt2" dump badging "$apk" | grep -E "^uses-permission" | grep -oE "name='[^']+'" | sed "s/name='//; s/'$//" | sort -u)

echo "APK 申请的权限："
echo "$used"

bad=0
while IFS= read -r p; do
  [ -z "$p" ] && continue
  ok=0
  for a in "${ALLOWED[@]}"; do [ "$p" = "$a" ] && ok=1; done
  if [ "$ok" = 0 ]; then echo "::error::计划外的权限：$p（要加的话先和用户确认，再改 .github/scripts/check-permissions.sh）"; bad=1; fi
done <<< "$used"
exit $bad
