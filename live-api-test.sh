#!/bin/sh
set -eu

: "${KIWIVM_VEID:?请通过 KIWIVM_VEID 环境变量提供测试实例 VEID}"
: "${KIWIVM_API_KEY:?请通过 KIWIVM_API_KEY 环境变量提供测试实例 API Key}"

BASE_URL="https://api.64clouds.com/v1"
TMP_DIR="${TMPDIR:-/tmp}/kiwivm-live-test-$$"
mkdir -m 700 "$TMP_DIR"
trap 'rm -rf "$TMP_DIR"' EXIT INT TERM

call_readonly() {
    action="$1"
    optional="${2:-false}"
    output="$TMP_DIR/response.json"
    http_code="$(curl --silent --show-error --output "$output" --write-out '%{http_code}' \
        --connect-timeout 12 --max-time 30 --request POST "$BASE_URL/$action" \
        --header 'Accept: application/json' \
        --header 'Content-Type: application/x-www-form-urlencoded; charset=UTF-8' \
        --data-urlencode "veid=$KIWIVM_VEID" \
        --data-urlencode "api_key=$KIWIVM_API_KEY")"

    if [ "$http_code" != "200" ]; then
        echo "FAIL  ${action} (HTTP ${http_code})"
        return 1
    fi

    if ! jq -e 'type == "object" and (.error == 0 or .error == null)' "$output" >/dev/null; then
        message="$(jq -r '.message // "未知 API 错误"' "$output")"
        if [ "$optional" = "true" ] && [ "$message" = "API: invalid request" ]; then
            echo "SKIP  ${action} (当前实例或套餐不支持此能力)"
            return 0
        fi
        echo "FAIL  ${action} (${message})"
        return 1
    fi

    keys="$(jq -r 'keys | join(", ")' "$output")"
    echo "PASS  ${action} [${keys}]"
}

command -v curl >/dev/null || { echo "缺少 curl"; exit 2; }
command -v jq >/dev/null || { echo "缺少 jq"; exit 2; }

failures=0
for action in \
    getServiceInfo \
    getLiveServiceInfo \
    getRawUsageStats \
    getAvailableOS \
    getAuditLog \
    snapshot/list \
    backup/list
do
    if ! call_readonly "$action"; then
        failures=$((failures + 1))
    fi
done

if ! call_readonly getAvailableLocations true; then
    failures=$((failures + 1))
fi

for action in getPolicyViolations getSuspensionDetails
do
    if ! call_readonly "$action" true; then
        failures=$((failures + 1))
    fi
done

if [ "$failures" -gt 0 ]; then
    echo "KiwiVM 只读验收完成：${failures} 个接口未通过"
    exit 1
fi

echo "KiwiVM 只读真实接口验收通过"
