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
- 首页以简短摘要说明功能。自动保护、Aurogon、闹钟和时间轴卡片可展开详细说明，高级设置默认收起。
- **首页卡片排序**：可在排序页面拖动调整功能卡片顺序；省电说明、外观和关于信息固定在页面底部。
- **轻量监控**：设置变更监听采用防抖处理；周期检查在 App 进程内执行，不使用重复精确闹钟或 WakeLock。

省电策略快捷入口会依次尝试小米省电设置、SecurityCenter 电池详情页与 Android 应用详情。不同 ROM 的入口可能有所差异。

## 开始使用

“权限管理”卡片会显示三项授权状态与用途。若仅使用核心 GMS 白名单修复，授予 `WRITE_SETTINGS` 即可。Aurogon FCM 规则与时间轴恢复设置使用 `WRITE_SECURE_SETTINGS`，时间轴监控在 Shizuku 不可用时可用 `DUMP` 读取进程退出记录。后两项可在卡片中通过 Shizuku 明确授权。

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

## 时间轴修复（Google 地图，可选功能）

时间轴修复默认关闭。这些操作会停止并重新启动 Google Play 服务，因此可能短暂中断推送；它们是针对地图时间轴的恢复尝试，不代表每次运行都能修复时间轴。

### 排程与 Shizuku 修复

开启时间轴排程后，WorkManager 会从所选时间附近开始每 24 小时尝试一次。Android 和 HyperOS 的省电策略可能延迟执行，这不是精确闹钟。排程需要正在运行且已授权的 Shizuku，并使用主要 Android 用户。关闭排程后仍可点击“立即执行修复 (Shizuku)”手动启动。

修复流程会先保存原始显示密度，再暂时将最小宽度调整为 640 dp，停止 Google 地图与 Google Play 服务，重新启动 Google Play 服务并打开地图。完成后会尝试恢复并验证原始密度。如果无法确认恢复，卡片和通知会保留密度恢复入口。只有在已开启 FCM 自动保护时，成功流程才会发送一次 FCM 唤醒请求。

卡片另有数字助理切换选项，可选择一个已安装的非 Google 助理，在重启前临时切换，再切回 Google 助理。也可单独点击“立即运行修复助手”，只修复助理角色，不调整密度、不重启 GMS，也不开启地图。

### 无障碍手动备用流程

“立即执行修复（无障碍）”是另一条由用户明确启动的备用流程。它通过系统设置页面停止 Maps 与 GMS，并需要 WRITE_SECURE_SETTINGS、屏幕亮起且设备解锁。用户点击修复后，如果权限已授予，App 会保留其他已启用的无障碍服务，自动启用自己的服务并等待服务连接，再开始操作系统页面。ROM、系统语言及版本差异可能导致页面识别失败；如果离开 Maps 或锁定屏幕，流程会中止并尝试恢复密度。

“修复后自动关闭无障碍服务”默认关闭。开启后，服务会在修复完成或中止后调用 disableSelf()。下次用户再次点击修复时，App 会在 WRITE_SECURE_SETTINGS 允许的情况下重新启用服务，无需手动进入无障碍设置。如果权限未授予、系统拒绝写入或密度状态无法验证，界面会提示处理方式，未确认的密度恢复仍会保留重试入口。

### GMS 重启监控

可选的 GMS 重启监控在保护服务运行期间约每 30 分钟检查一次。它只表示 GMS 主进程重新启动，不代表时间轴一定故障。屏幕关闭或锁定且 Shizuku 可用时，监控会尝试自动修复；其他情况会等待手动操作并提供通知。首次检查、手机重启及本应用自身造成的 GMS 重启会用于建立基准。

首次启用监控时会通过 Shizuku 授予 DUMP，以便 Shizuku 不可用或绑定失败时读取 Android 的 GMS 进程退出记录。退出记录可能有限或无法读取。自动修复失败后会等待六小时再试。通知可手动修复或忽略，通知渠道可单独管理。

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
