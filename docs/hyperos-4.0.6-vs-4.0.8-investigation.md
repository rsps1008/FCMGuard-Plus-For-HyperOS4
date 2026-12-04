# HyperOS 4.0.6.0 vs 4.0.8.0（XPBCNXM）系統元件逆向調查紀錄

本文件記錄針對 HyperOS `4.0.6.0.XPBCNXM` 與 `4.0.8.0.XPBCNXM` 系統 APK／JAR 的靜態逆向比對過程，用於評估 **FCM Guard for HyperOS** 是否需要針對 `4.0.8.0` 調整白名單保護邏輯、深層連結或權限策略。

## 1. 調查環境與工具

- **反組譯／解包**：Apktool `3.0.3`（`apktool_3.0.3.jar`）
- **Java 反編譯**：JADX `1.5.2`（對大型多 DEX APK 如 `SecurityCenter.apk` 採先拆單一 `classesN.dex` 再指定目標類別反編譯，以縮短分析時間）
- **執行環境**：Windows + JDK 21（`C:\Program Files\Java\jdk-21.0.10`）
- **分析範圍**：純靜態分析（Manifest、Smali、反編譯 Java 與資源檔）；未在實機執行 `4.0.8.0` runtime 測試。

## 2. 樣本清單與雜湊值

| ROM 版本 | 檔案 | 大小（Bytes） | SHA-256 |
|---|---|---:|---|
| `4.0.6.0.XPBCNXM` | `SettingsProvider.apk` | 521,478 | `9B05E70C62BD85BDAD8B6628E1C7D0DBC5188BB4EB092E28588CDAF2CD2D13D2` |
| `4.0.6.0.XPBCNXM` | `PowerKeeper.apk` | 10,390,370 | `164F2B6271EEF11AFAF5C97984011F01329173099ACCF69BADA3B815A26CBD44` |
| `4.0.6.0.XPBCNXM` | `Joyose.apk` | 2,342,889 | `0FE1E75378B6080D7E8C7B430672A466EA6BF996546049E9FB5DB35774DE66CA` |
| `4.0.6.0.XPBCNXM` | `miui-services.jar` | 20,692,728 | `CA66023435BE866604830E512B4D86AAC0DD33428801FEE5BC4363CA9FAA6AB1` |
| `4.0.8.0.XPBCNXM` | `SettingsProvider.apk` | 521,478 | `9B05E70C62BD85BDAD8B6628E1C7D0DBC5188BB4EB092E28588CDAF2CD2D13D2` |
| `4.0.8.0.XPBCNXM` | `PowerKeeper.apk` | 10,390,370 | `6D9EEFF68EF528775999EE8D15203C409E79F39D982FE04C4120A05B1BC7F473` |
| `4.0.8.0.XPBCNXM` | `Joyose.apk` | 2,351,081 | `6A318270760C7BD9811039772F9229B55A2C3502DCE910FF92BF3097E2F128C1` |
| `4.0.8.0.XPBCNXM` | `miui-services.jar` | 20,721,896 | `6AFAF35A65F057E4FB5CECC19A7449BE17749B7B93E3AB44F288076800EE81B3` |
| `4.0.8.0.XPBCNXM` | `SecurityCenter.apk` | 80,524,009 | `E53A09E38772327E059F74CDAF02E8B3674F9F001E3EEA29F10F77FDA25448C6` |

## 3. 逐一元件比對過程與發現

### 3.1 `SettingsProvider.apk`

- `4.0.6.0` 與 `4.0.8.0` 的 SHA-256 完全一致（`9B05E70C...2D13D2`），位元組級無差異。
- FCM Guard 依賴的 `Settings.System` / `Settings.Global` 寫入模型在 `SettingsProvider` 層無變化。

### 3.2 `PowerKeeper.apk`

- 兩版解包比對顯示核心 `MILLET_NO_RESTRICT_APP` 生成與 `UserConfigure` 邏輯維持不變。
- 重要確認：**`com.miui.powerkeeper.ui.HiddenAppsConfigActivity` 與 `miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY` 在 `4.0.6.0` 與 `4.0.8.0` 皆已移除**。因此舊版 HyperOS 3 的省電策略深層連結在 HyperOS 4 無法直接命中 `PowerKeeper`。

### 3.3 `Joyose.apk`

- 檢查 `com.xiaomi.joyose.utils.r` 對 `Settings.System["com.miui.game.allowlist"]` 的操作路徑。
- `Joyose` 仍會在遊戲預下載／清理流程中修改或清空 `com.miui.game.allowlist`；這代表 `GuardService` 對 `com.miui.game.allowlist` 的 `ContentObserver` 與 30 分鐘巡檢在 `4.0.8.0` 仍屬必要。

### 3.4 `miui-services.jar`

- 以 `\\?\` 長路徑前綴解包並比對 `4.0.6.0` 與 `4.0.8.0` 類別差異，重點檢查 Greezer／Aurogon／Autostart 相關核心類別：
  - `MILLET_NO_RESTRICT_APP`、`com.miui.game.allowlist`、`aurogon_enable` 與 `cloud_aurogon_alarm_allow_list` 的鍵名、解析格式與讀取路徑未變更。
  - `com.android.server.am.AutoStartManagerServiceStubImpl` 在 `4.0.8.0` 仍以 `AppOpsManager` op `10008`（`OP_AUTO_START`）判斷服務啟動與重啟放行，與專案 `AutostartStatusReader` / `ShizukuAutostartService` 讀寫的 op `10008` / `10053` 一致。

### 3.5 `SecurityCenter.apk`（`13.8.0-261020.0.1`，`versionCode: 40001380`，`targetSdk: 36`）

#### (1) 省電策略深層連結遷移至 `PowerDetailActivity`

1. 檢查 `AndroidManifest.xml` 確認 `SecurityCenter` 未宣告 `miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY`。
2. 追蹤應用程式資訊頁 `com.miui.appmanager.ApplicationsDetailsFragment.Z3()`（點擊 `"app_power_pref"`「省電策略」時的處理函式），確認其改為啟動：
   - **Package**：`com.miui.securitycenter`
   - **Activity**：`com.miui.powercenter.legacypowerrank.PowerDetailActivity`
   - **Manifest 屬性**：`android:exported="true"`，**無 `android:permission` 限制**。
3. 反編譯 `PowerDetailActivity` 與 `PowerDetailFragment` 確認：
   - 版面為 `pc_power_usage_details.xml`，提供四選一單選項目（`radiobutton_no_restrict` / `radiobutton_miui_auto` / `radiobutton_restrict_running` / `radiobutton_restrict_bg`），並透過 `IPowerKeeper.W8(Bundle)` 與 `com.miui.powerkeeper.PowerKeeperBackgroundService` 同步。
   - `PowerDetailFragment.onCreate()` 讀取的 Intent Extras：
     - `package_name`（`String`）：覆蓋目標套件名（若非 `"android"`）。
     - `iconPackage`（`String`）：目標套件圖示來源。
     - `title`（`String`）：標題文字（為 `null` 時會自動透過 `PackageManager` 解析）。
     - `uid`（`int`）：預設 `0` 時會自動以 `PackageManager.getPackageUid(pkg, 0)` 解析。
     - `showMenus`（`boolean`）：`ApplicationsDetailsFragment.Z3()` 傳入 `false`，避免頁面頂部出現重複的強制停止／解除安裝選單。
4. 因專案 `AndroidManifest.xml` 的 `<queries>` 已包含 `<package android:name="com.miui.securitycenter" />`，補上此 fallback 不需新增任何權限或 `<queries>`。

#### (2) 其他深層連結相容性檢查

| Activity | Manifest 狀態 | 專案相容性 |
|---|---|---|
| `com.miui.permcenter.autostart.AutoStartManagementActivity` | `exported="true"`、無權限限制、具 `miui.intent.action.OP_AUTO_START` | 與 `HyperOsSettings.openAutoStartManager()` 相容 |
| `com.miui.permcenter.permissions.PermissionsEditorActivity` | `exported="true"`、無權限限制、讀取 `extra_pkgname` | 與 `HyperOsSettings.openAppPermissionEditor()` 相容 |
| `WakePathManagerActivity` | 需要 `com.miui.securitycenter.permission.SYSTEM_PERMISSION_DECLARE`（`signatureOrSystem`） | 不可由一般第三方 App 直接跳轉 |
| `AppBackgroundManagerActivity` | `exported="false"` | 不可由一般第三方 App 直接跳轉 |

#### (3) `SystemSettingsProtectedService` 寫入保護清單

- `miui.security.SystemSettingsProtectedService` 會透過 `SecurityManagerService.pushWriteSettingsWhiteList()` 鎖定特定 `Settings.System` 鍵值。
- 靜態確認其硬編碼受保護清單僅包含 9 個認證／應用鎖相關鍵值：
  `deviceLevelList`、`access_control_lock_enabled`、`auth_countDownTimer_deadline`、`auth_wrong_password_attempt_num`、`auth_wrong_face_attempt_num`、`privacy_add_account_md5`、`app_lock_add_account_md5`、`device_lock_uninstall_trigger_time`、`device_lock_uninstall_interval_time`（另支援雲控模組 `perm_settings_protect` / `protected_settings_list`）。
- **結論**：`MILLET_NO_RESTRICT_APP`、`com.miui.game.allowlist` 與 `cloud_aurogon_alarm_allow_list` 皆不在封鎖清單中。

#### (4) 發現第二個會清空 `com.miui.game.allowlist` 的元件

- `SecurityCenter.apk` 內含 `com.xiaomi.game.predownload.workmanager.PreDownloadJobService`（輔助類別 `in.d`）。
- 雖然 `in.d.c()` 修正了 `Joyose` 單筆移除套件時的 `Arrays.asList` bug，但任務結束時呼叫的 `in.d.d(Context)` 仍會直接將 `Settings.System["com.miui.game.allowlist"]` 覆寫為 `""`（空字串）。
- **結論**：現有 `GuardService` 對 `com.miui.game.allowlist` 的 `ContentObserver`（400ms debounce）與 30 分鐘進程內巡檢可自動攔截補回，不需改動監聽邏輯。

#### (5) 自啟動（Autostart）雙層架構觀察

- `AppOpsManagerCompat` 確認常數為 `OP_AUTO_START = 10008`（`0x2718`）、`OP_AUTO_START_SWITCH = 10053`（`0x2745`），與 `miui-services.jar` 實際攔截依據一致。
- 但 `AutoStartManagementActivity` UI 清單本身透過 `com.miui.permission.PermissionManager` 讀寫 `content://com.lbe.security.miui.permmgr/active`（`PERM_ID_AUTOSTART = getCompatPermId(14L)`），且在 UI 手動關閉自啟動時會排程 400ms 延遲的 `ForceStopPackageRunnable`。
- 因目前樣本未包含 `com.lbe.security.miui` APK，Shizuku 透過 `cmd appops set` 寫入 `10008/10053` 後是否會反向同步到 LBE 資料庫與 `AutoStartManagementActivity` UI 顯示，屬於未驗證邊界。

## 4. 專案處理結果與驗證

### 已套用變更

- 更新 `app/src/main/java/com/rsps1008/fcmguard/HyperOsSettings.java` 的 `openBatterySettings()`，在 `HiddenAppsConfigActivity` 之後、`openAppDetails()` 之前新增 `PowerDetailActivity` fallback。
- 同步摘要至 `docs/powerkeeper-os3-os4-fcm-investigation.md`。

### 自動化驗證

- `python tools/check_layout_profiles.py`：通過（`320dp`、`360dp`、`393dp`、`411dp`、`430dp`、`480dp` 與各卡片檢查全數通過）。
- `.\gradlew.bat :app:assembleDebug --stacktrace`（JDK 21）：`BUILD SUCCESSFUL`（維持預期中的 `minSdkVersion (23) > targetSdkVersion (22)` 警告）。

### 未驗證範圍（需實機確認）

- 尚未在 HyperOS `4.0.8.0.XPBCNXM` 實機安裝驗證點擊「省電策略」是否直接進入 `PowerDetailActivity` 並正確顯示／保存選項。
- 尚未在實機驗證 `com.lbe.security.miui` 對 Shizuku 修改 AppOps `10008/10053` 後的 UI 同步行為。
- 靜態分析與 APK 編譯成功不代表實機 FCM 推播到達率或背景保活效果。
