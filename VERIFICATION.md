# 验证记录

验证日期：2026-07-16

## 自动化验证

- Android 单元测试与 API 集成测试：`./build-local.sh testDebugUnitTest`
- Debug APK 构建：`./build-local.sh assembleDebug`
- Android 模拟器原生界面冒烟测试：`./smoke-test.sh`
- WebView 残留检查：应用源码不包含 `WebView`、`android.webkit`、网页登录地址或网页布局。

## 真实 KiwiVM 只读 API

已使用真实实例通过 `live-api-test.sh` 验证：

- `getServiceInfo`
- `getLiveServiceInfo`
- `getRawUsageStats`
- `getAvailableOS`
- `snapshot/list`
- `backup/list`

`getAvailableLocations` 会根据实例、套餐和机房能力返回可用位置，或返回 `API: invalid request`。应用与验收脚本均将后一种情况识别为当前实例不支持迁移，而非鉴权或网络故障。

凭据未写入项目、测试报告或本记录。

## 安全边界

自动化测试没有对真实实例执行开关机、强制停止、重装、迁移、快照恢复、密码重置或配置变更。上述流程通过本地模拟 API、参数校验和交互保护测试覆盖，避免对真实服务器造成未经授权的影响。
