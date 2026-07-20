#!/bin/sh
set -eu

ADB="${ADB:-.toolchains/android-sdk/platform-tools/adb}"
APK="app/build/outputs/apk/debug/app-debug.apk"
PACKAGE="com.example.currenttimedialog"

dump_ui() {
    target="$1"
    attempt=1
    while [ "$attempt" -le 5 ]; do
        "$ADB" shell rm -f "$target" >/dev/null 2>&1 || true
        "$ADB" shell uiautomator dump "$target" >/dev/null 2>&1 || true
        if "$ADB" shell test -s "$target"; then
            return 0
        fi
        attempt=$((attempt + 1))
        sleep 1
    done
    echo "FAIL: unable to capture Android UI hierarchy"
    return 1
}

"$ADB" get-state >/dev/null
"$ADB" install -r "$APK" >/dev/null
"$ADB" shell am force-stop "$PACKAGE"
"$ADB" shell am start -W -n "$PACKAGE/.MainActivity" | rg -q "Status: ok"
dump_ui /sdcard/kiwivm-smoke.xml
"$ADB" shell cat /sdcard/kiwivm-smoke.xml | rg -q 'text="服务器"'
"$ADB" shell cat /sdcard/kiwivm-smoke.xml | rg -q 'text="动态"'
"$ADB" shell cat /sdcard/kiwivm-smoke.xml | rg -q 'text="我的"'

# 服务器列表和新增入口均位于“我的”。
"$ADB" shell input tap 890 2250
dump_ui /sdcard/kiwivm-mine.xml
"$ADB" shell cat /sdcard/kiwivm-mine.xml | rg -q 'text="服务器管理"'
"$ADB" shell cat /sdcard/kiwivm-mine.xml | rg -q 'text="服务器列表"'
"$ADB" shell cat /sdcard/kiwivm-mine.xml | rg -q 'text="添加服务器"'

# 服务器列表必须是“我的”的独立下属页面。
"$ADB" shell input tap 500 980
dump_ui /sdcard/kiwivm-server-list.xml
"$ADB" shell cat /sdcard/kiwivm-server-list.xml | rg -q 'text="服务器列表"'
"$ADB" shell cat /sdcard/kiwivm-server-list.xml | rg -q 'resource-id="com.example.currenttimedialog:id/backButton"'
if "$ADB" shell cat /sdcard/kiwivm-server-list.xml | rg -q 'resource-id="com.example.currenttimedialog:id/bottomNav"'; then
    echo "FAIL: server list still shows bottom navigation"
    exit 1
fi
"$ADB" shell input keyevent 4

# 添加服务器必须从“我的”进入独立页面：有返回按钮，且隐藏底部导航。
"$ADB" shell input tap 500 1150
dump_ui /sdcard/kiwivm-add-page.xml
"$ADB" shell cat /sdcard/kiwivm-add-page.xml | rg -q 'text="添加服务器"'
"$ADB" shell cat /sdcard/kiwivm-add-page.xml | rg -q 'resource-id="com.example.currenttimedialog:id/backButton"'
"$ADB" shell cat /sdcard/kiwivm-add-page.xml | rg -q 'text="‹ 返回"'
"$ADB" shell cat /sdcard/kiwivm-add-page.xml | rg -q 'text="验证并添加"'
if "$ADB" shell cat /sdcard/kiwivm-add-page.xml | rg -q 'resource-id="com.example.currenttimedialog:id/bottomNav"'; then
    echo "FAIL: secondary page still shows bottom navigation"
    exit 1
fi

# 系统返回键应返回一级页面。
"$ADB" shell input keyevent 4
dump_ui /sdcard/kiwivm-back.xml
"$ADB" shell cat /sdcard/kiwivm-back.xml | rg -q 'resource-id="com.example.currenttimedialog:id/bottomNav"'

# “我的”中的应用锁也必须是独立页面。
lock_opened=false
for y in 1450 1490 1530; do
    "$ADB" shell input tap 500 "$y"
    dump_ui /sdcard/kiwivm-lock-page.xml
    if "$ADB" shell cat /sdcard/kiwivm-lock-page.xml | rg -q 'text="应用锁"' \
        && "$ADB" shell cat /sdcard/kiwivm-lock-page.xml | rg -q 'resource-id="com.example.currenttimedialog:id/backButton"'; then
        lock_opened=true
        break
    fi
done
if [ "$lock_opened" != "true" ]; then
    echo "FAIL: unable to open app lock subpage"
    exit 1
fi
if "$ADB" shell cat /sdcard/kiwivm-lock-page.xml | rg -q 'resource-id="com.example.currenttimedialog:id/bottomNav"'; then
    echo "FAIL: settings subpage still shows bottom navigation"
    exit 1
fi

echo "Native UI smoke test passed"
