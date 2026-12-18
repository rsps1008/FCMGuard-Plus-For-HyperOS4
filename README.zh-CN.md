<p align="center">
  <a href="README.md">繁體中文</a> · <a href="README.zh-CN.md"><strong>简体中文</strong></a>
</p>

<p align="center">
  <img src="docs/icon-fcmguard-plus.svg" width="180" alt="FCM Guard+ 图标" />
</p>

# FCM Guard+ for HyperOS

**为中国版 HyperOS 设计的 FCM 后台防护工具。** 通过保留小米系统的 GMS 免限制项目，并管理部分 Aurogon 规则，降低 Google Play 服务后台冻结造成推送延迟或中断的机会。

[下载最新版本](https://github.com/rsps1008/FCMGuard-HyperOS/releases/latest) · [查看研究报告](docs/powerkeeper-os3-os4-fcm-investigation.md)

> 本工具不能保证每个 App 的通知都即时送达。推送还会受到接收 App 自身的自启动、电池策略、网络以及 HyperOS 后台政策影响。

## 项目方向

FCM Guard+ 是独立的 Android App，重点是使用普通 App 可用的系统设置权限，维护 GMS 的重要后台设置，并提供可选的 HyperOS 4 夜间防护及 Aurogon 管理功能。核心 GMS 白名单修复不依赖 Root、常驻 ADB 或 Shizuku。

本项目采用保守的维护方式：保留设置中已有的其他套件、不在状态正常时重复写入、将各项防护分别开关，并在可行时读回设置确认结果。小米私有设置和广播属于厂商接口，功能会随 ROM 版本而异。

## 功能

- **Google Play 服务免限制保护**：检查 `Settings.System.MILLET_NO_RESTRICT_APP`，确保 `com.google.android.gms` 在清单中并保留其他项目；实际修复或手动唤醒时会一并发送小米解冻辅助广播与 `GCM_RECONNECT` 重连请求。也可将 Google 位置记录加入小米省电白名单，关闭选项不会移除已有项目。
- **自动保护**：监听目标设置变化，并提供 30 分钟的进程内检查。建议保留低优先级常驻通知。静默模式的后台和开机启动可能受 Android 8 及以上限制，HyperOS 也可能停止服务。
- **Aurogon FCM 防护**：选择性管理 `Settings.Global.aurogon_enable` 中的 FCM 广播规则，扫描符合条件的 FCM App，保留非本功能管理的已有规则，并在系统已设置 `broadcastctrl:false`（全局停用广播限制）时不覆盖该标志。需要另外取得 `WRITE_SECURE_SETTINGS`；自动授权设置会在 App 内清楚引导。
- **Aurogon 闹钟防护**：管理 `Settings.System.cloud_aurogon_alarm_allow_list`。同步时加入 GMS、符合条件的 FCM App，并保留 ROM 内置的三个套件及其他已有项目；可还原为仅含内置项目的默认清单。
- 手动同步 Aurogon 规则或闹钟清单时，程序不会主动将页面滚回先前位置。 清除规则会保留自动同步开关，后续同步可能重新加入规则。
- 保存、修复和唤醒结果会以提示消息显示。Shizuku 操作失败时可打开并复制详细消息。
- **HyperOS 4 夜间防护（实验性）**：管理 `com.miui.game.allowlist` 中与 GMS 有关的项目，降低特定中国版 HyperOS 4 夜间冻结路径的影响机会。此设置可能全天有效并增加后台活动；停用时会根据记录的项目所有权清理。
- **FCM App 助手**：根据 FCM/GCM manifest 接收组件寻找可能使用 FCM 的 App，只读标示处于 `FLAG_STOPPED`（强行停止，FCM 无法唤醒）的应用，并在 ROM 允许时只读显示 Xiaomi 自启动状态。无法确认时会显示未知，不会猜测。
- **可选 Shizuku 控制与权限检查**：用户明确授权后，可通过 Shizuku 修改个别 App 的 Xiaomi 自启动项目（兼容缺少 `10053` 的 ROM 并写入设置持久化）或一键解除 `FLAG_STOPPED` 状态；若检测到未开启小米“USB 调试（安全设置）”，会显示提示并提供前往开发者选项的快捷入口。一般扫描仍为只读。
- **Google 地图时间轴恢复（需 Shizuku）**：提供可选的每 24 小时排程或手动运行，通过暂时调整显示密度与重启 GMS 恢复中国版 ROM 上的地图时间轴，并可选择性切换数字助理一并修复 Gemini；也可单独立即运行助理切换修复。时间轴卡片可选保护 Google 位置记录（`com.google.android.gms.location.history`）。
- **首页卡片排序**：可在排序页面拖动调整功能卡片顺序；省电说明、外观和关于信息固定在页面底部。
- **轻量监控**：设置变更监听采用防抖处理；周期检查在 App 进程内执行，不使用重复精确闹钟或 WakeLock。

## 开始使用

1. 从 [GitHub Releases](https://github.com/rsps1008/FCMGuard-HyperOS/releases/latest) 下载并安装 APK。
2. 在系统设置中允许 FCM Guard+“修改系统设置”，再按“立即修复”确认 GMS 已在免限制清单中。
3. 开启“自动保护”。如果状态卡提示 FCM Guard+ 受省电限制或自启动未完全开启，可点击对应按钮前往系统设置。请将省电策略设为“无限制”并开启自启动。无法读取自启动状态时，不会显示自启动警告。
4. 只启用需要的 Aurogon、夜间防护或时间轴恢复功能。Aurogon FCM 规则需先完成卡片中的权限设置；闹钟清单与夜间防护需要“修改系统设置”权限。
5. 若只有单一 App 收讯延迟，请另外检查该 App 在 HyperOS 中的自启动、电池限制和通知设置。

FCM Guard+ 的应用 ID 为 `com.rsps1008.fcmguard`。Android 会把不同应用 ID 视为不同 App，因此旧版权限和 App 内设置不会自动迁移。若要移除旧版，请先关闭旧版夜间防护并完成清理程序。

## 各项设置的作用

| 设置 | 管理内容 | 权限与范围 |
|---|---|---|
| `MILLET_NO_RESTRICT_APP` | 将 Google Play 服务保留在小米免限制清单；Location History 可选 | 用户授予“修改系统设置”；Location History 默认关闭，关闭时保留清单中的已有项目 |
| `aurogon_enable` | Aurogon FCM 广播规则 | 需要 `WRITE_SECURE_SETTINGS`；只更新本功能管理的规则 |
| `cloud_aurogon_alarm_allow_list` | Aurogon 冻结期间暂存闹钟的允许清单 | 用户授予“修改系统设置”；该清单本身不会阻止 App 冻结 |
| `com.miui.game.allowlist` | 特定 HyperOS 4 夜间 GMS 防冻结路径 | 用户授予“修改系统设置”；实验性、限 ROM |

“闹钟防护”只影响 Aurogon 是否在 App 冻结时暂存其闹钟，并不代表防止冻结，也不会绕过 WakePath。`aurogon_enable` 广播规则会影响相应 FCM 广播能否按小米规则发送给 App；这与 GMS 的 `MILLET_NO_RESTRICT_APP` 是不同设置。

## 进阶可选功能：Google 地图时间轴恢复（需 Shizuku）

“恢复 Google 地图时间轴（需 Shizuku）”默认关闭。开启后，WorkManager 会从下一次所选时分开始排程，每 24 小时运行一次。实际运行时间可能因 Android 的省电策略而推迟。即使 FCM 自动保护服务未运行，也可由系统派发此任务。需要 Shizuku 正在运行且已授权，并使用手机的主要 Android 用户。

WorkManager 会在 APK 的 Manifest 合并 `WAKE_LOCK` 权限，由库与 Android 管理排程。不使用精确闹钟。

即使排程关闭，也能点击“立即运行”。手动运行不会重设排程；若当天自动排程已运行过，重新调整排程起点时分会自动重置当日运行记录，使新设置的当日稍晚时间仍可运行。卡片会显示上次运行的时间和结果，失败时可以查看该次命令与退出码。日志仅保存在设备上。

运行时会暂时将最小宽度调为 640 dp、强制停止 Google 地图与 Google Play 服务，启动 Google Play 服务后打开地图，等待 20 秒后恢复原始显示密度并返回桌面首页。另提供“同时修复 Gemini 助理（切换数字助理）”可选开关：开启时可自行选择手机上现有的非 Google 数字助理 App（默认为 ChatGPT），在重启 Google Play 服务前先切换至该助理、启动后再切回 Google；若关闭此开关则会跳过这两条切换命令，也无需安装第三方数字助理。如果中途失败或超时，程序会尝试恢复数字助理与原始显示密度。Google Play 服务重启期间推送可能短暂中断。如果已开启 FCM 自动保护，流程成功后会发送一次 FCM 唤醒请求。请在地图中确认时间轴。 若无法确认密度已恢复，请在时间轴卡片或通知中选择恢复显示密度。Shizuku 路径需要 Shizuku 授权；恢复时会核对之前保存的密度。

时间轴卡片另有“立即运行修复助手”按钮，会使用所选的非 Google 助理（默认为 ChatGPT）进行一次助理切换，再切回 Google 助理（Gemini），并读回角色持有者以确认结果。这个单独操作需要 Shizuku 授权，不会调整显示密度、重启 Google Play 服务或打开地图；如果切换中途失败，程序会尝试切回 Google 助理。

## HyperOS 3 与 HyperOS 4 研究

本项目附有根据两份用户提供的 `miui-services.jar`、PowerKeeper 相关分析及设备观察整理的[研究报告](docs/powerkeeper-os3-os4-fcm-investigation.md)。目前的分析显示，OS3 与 OS4 的后台限制路径并不完全相同；部分 HyperOS 4 版本另有夜间冻结 GMS 的程序路径。静态代码只能说明 ROM 中存在相关机制，不能单独证明特定手机某次漏消息就是该路径所致。

报告也整理用户实测条件、`miui.os.Build` 区域判定线索、Aurogon 设置差异及证据限制。ROM 样本位于 [`docs/rom-samples/miui-services/`](docs/rom-samples/miui-services/)。结果只适用于所分析的版本，其他中国版／国际版 ROM 可能不同。

### 原项目与上游研究致谢

本项目由 [ReedGAOOO/FCMGuard-HyperOS](https://github.com/ReedGAOOO/FCMGuard-HyperOS) 延续而来，感谢 ReedGAOOO 创建并开源原始 FCMGuard 项目，为本项目持续维护和开发提供起点。目前版本由本项目维护者继续更新。

感谢 [dingwen07/hyperos-fcm-fix](https://github.com/dingwen07/hyperos-fcm-fix) 公开其 HyperOS GMS／FCM／Greezer 实机调查与系统代码分析。该项目的研究记录了 GMS 被 Greezer 冻结的路径、`MILLET_NO_RESTRICT_APP` 的作用边界，以及 HyperOS 4 夜间冻结的相关证据，为本项目进一步比较 ROM 行为提供重要参考。

FCM Guard+ 是另一个独立实现，功能范围、权限策略与代码均自行维护；本项目引用其公开研究作为技术参考，没有把对方的代码作为本项目代码。请同时阅读[上游调查文件](https://github.com/dingwen07/hyperos-fcm-fix/blob/main/docs/xiaomi-hyperos-gms-fcm-greezer-investigation.md)、[`MILLET_NO_RESTRICT_APP` 重写机制调查](https://github.com/dingwen07/hyperos-fcm-fix/blob/main/docs/xiaomi-millet-no-restrict-app-rewrite-investigation.md)与[HyperOS 4 夜间调查](https://github.com/dingwen07/hyperos-fcm-fix/blob/main/docs/xiaomi-hyperos4-nighttime-fcm-investigation.md)。

目前项目功能已从 [dingwen07/hyperos-fcm-fix](https://github.com/dingwen07/hyperos-fcm-fix/commit/fe594239b01ba4b67d60da764683cadd13e5d287)（`fe594239b01ba4b67d60da764683cadd13e5d287`，`v0.3.1` tag）与 [ReedGAOOO/FCMGuard-HyperOS](https://github.com/ReedGAOOO/FCMGuard-HyperOS/commit/399af21591c90cfc2c9d5439eb2d3e6471f5013a)（`399af21591c90cfc2c9d5439eb2d3e6471f5013a`，`v2.0.1` tag）同步更新。

## 权限与隐私

核心白名单修复、闹钟允许清单与夜间防护使用用户授予的“修改系统设置”能力。Aurogon FCM 规则需要额外 `WRITE_SECURE_SETTINGS`。自启动修改是可选功能，需要明确授权 Shizuku；App 不会自行开启 USB 或无线调试。

核心功能不需要 Root。可选的时间轴无障碍备用流程仅在用户明确启动修复后读取系统设置页面。FCM Guard+ 不使用 VPN、悬浮窗、设备管理员、账号读取或网络流量抓取，也不要求 `QUERY_ALL_PACKAGES`。App 扫描使用受限的套件可见性查询。

## 支持与限制

- 需要 Android 6.0（API 23）或更新版本，以及已安装且可正常使用的 Google Play 服务。
- 主要针对 Xiaomi／Redmi／POCO 中国版 HyperOS；不同机型、系统版本及 PowerKeeper 版本可能有不同结果。
- `MILLET_NO_RESTRICT_APP`、Aurogon 规则、闹钟清单及夜间策略均为小米私有接口，系统更新可能改变其格式或行为。
- 自动修复依赖 FCM Guard+ 进程能够运行。省电策略、强行停止、厂商后台限制或系统调度都可能中断服务。
- 写入成功或读回一致只代表设置值符合预期，不等于已验证系统解除冻结、FCM socket 持续连接，或接收 App 已显示通知。
- 夜间防护仍属实验性；需以目标手机的实际 ROM、长时间熄屏与推送测试验证耗电及效果。

## 构建

使用 Android Studio 或在 Windows 环境中使用 JDK 21 构建。项目保留 `targetSdk 22`，以兼容小米私有设置的用户授权路径；构建时出现 `minSdk 23` 高于 `targetSdk 22` 的警告是当前设置的结果。

```powershell
python tools/check_layout_profiles.py
.\gradlew.bat :app:assembleDebug
```

## 许可

本项目采用 MIT License，详见 [LICENSE](LICENSE)。

可选的时间轴监控会在保护服务运行期间约每 30 分钟检查 GMS 主进程。检测到重启后，屏幕关闭或锁定时可通过 Shizuku 尝试修复，其他时候会提供手动修复通知。首次检查、手机重启和本应用执行的修复会用于建立基准。休眠或进程结束可能延迟检查。通知渠道可独立于常驻通知设置。

### GMS 重启检测与手动备用修复

可选的 GMS 重启监控在保护服务运行期间约每 30 分钟检查。首次启用时可通过 Shizuku 授予 `DUMP`，使 Shizuku 不可用时能够读取 GMS 主进程的退出记录。绑定失败时也会尝试读取退出记录。自动修复失败后会等待六小时再尝试。记录数量有限，进程退出也不一定意味着时间轴失效。

重启通知提供“修复”和“忽略”。修复会打开 App 并请求 Shizuku 授权。也可在时间轴卡片手动选择无障碍备用流程。备用流程需要 `WRITE_SECURE_SETTINGS`、启用 FCM Guard 无障碍服务，并保持屏幕亮起及解锁。流程会暂时更改显示密度，在系统设置中停止地图与 Google Play 服务，再打开地图并尝试恢复密度。系统页面因 ROM、语言及版本而异，可能失败。离开地图或锁定屏幕时会中止并尝试恢复。

时间轴卡片也提供“立即执行修复（无障碍）”按钮，可手动启动相同的备用流程。首次使用须启用无障碍服务，并保持手机亮屏及解锁。
