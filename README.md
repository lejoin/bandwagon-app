# KiwiVM 移动控制台

通过 BandwagonHost KiwiVM API 管理 VPS 的纯原生 Android 应用。

当前能力：

- 添加并在线验证 VEID 与 API Key；
- 使用 Android Keystore 加密本机凭据；
- 查看多台 VPS 的状态、IP、位置、系统和资源信息；
- 执行开机、关机和重启操作并跟踪状态；
- 查看本机操作动态和 API 能力边界；
- 全程使用 HTTPS POST，不在 URL、日志或界面中暴露 API Key。
- 查看 KiwiVM 审计日志，并通过受保护的 `basicShell/exec` 页面执行单条命令；命令内容不写入本机日志。
- 展示 Swap、系统负载、CPU/磁盘限速、滥用分数，并查询策略违规与封禁详情。
- 添加服务器、服务器详情、监控、快照、备份、网络、系统、凭据和设置均使用统一风格的独立页面；弹窗只用于操作确认。

应用不包含 WebView、网页登录或网页兜底。账户、购买、续费、付款和工单不属于 KiwiVM API 能力，因此不在 App 中提供。

## 构建与测试

```bash
./build-local.sh testDebugUnitTest assembleDebug
./smoke-test.sh
```

调试安装包输出到 `app/build/outputs/apk/debug/app-debug.apk`。

## 真实 KiwiVM 只读验收

以下脚本仅调用查询接口，不会开关机、重装、迁移或更改服务器配置。凭据仅通过环境变量传入，不会写入项目或测试报告：

```bash
KIWIVM_VEID="..." KIWIVM_API_KEY="..." ./live-api-test.sh
```

破坏性接口应使用专门的测试 VPS，并在确认可丢弃数据后单独验收。
