# HyperOS 4.0.8.0 vs 4.0.10.0（XPBCNXM）調查

## 結論

建議在 HyperOsSettings.openBatterySettings() 加入 SecurityCenter 的
PowerDetailActivity fallback，置於既有 PowerKeeper 入口之後、Android
應用程式詳細資料之前。現有程式尚未包含此 fallback。其餘核心保護邏輯
目前沒有足夠證據需要修改。

## 樣本與方法

4.0.10.0 由連線手機透過 adb pull 取得，存於 docs/4.0.10.0.XPBCNXM/。
使用 Apktool 3.0.3 解組 PowerKeeper、SecurityCenter、Joyose 與
miui-services，與 4.0.8.0 比較指定 Smali 類別。使用 aapt 35 檢查
SecurityCenter Manifest。另比對五個樣本的相關 DEX 字串。

## 發現

- SettingsProvider.apk 的 SHA-256 與 4.0.8.0 相同
  （9B05E70C62BD85BDAD8B6628E1C7D0DBC5188BB4EB092E28588CDAF2CD2D13D2）。
- SecurityCenter 的 PowerDetailActivity 仍 exported，該 activity
  的 Manifest 宣告未見額外 permission。其主類別 Smali 相同。
  PowerDetailFragment 有資源 ID 與對話框變動，尚未完整驗證資源語意。
  既有 4.0.8.0 報告記載 package_name、iconPackage、showMenus 等參數。
- AutoStartManagementActivity、PermissionsEditorActivity 的主類別
  Smali 相同，Manifest 仍宣告 exported。
- SystemSettingsProtectedService 與 SecurityCenter 的 in.d 類別
  Smali 相同，既有 allowlist 清除風險仍值得保留監聽。
- miui-services 的 AutoStartManagerServiceStubImpl，以及 PowerKeeper
  的 UserConfigure、GlobalFeatureConfigure、GlobalFeatureConfigureHelper、
  CloudDatabaseHelper、ActiveStateController 主類別 Smali 相同。
- Joyose 的 allowlist 工具類別由 r 改名為 s，所比較的方法差異主要為
  混淆名稱及呼叫參照，仍可見 allowlist 寫入與清空路徑。
- 所選關鍵 DEX 字串集合未增減，包括 MILLET_NO_RESTRICT_APP、
  com.miui.game.allowlist、aurogon_enable、cloud_aurogon_alarm_allow_list
  及相關入口名稱。這項字串比較無法單獨證明執行行為相同。

## 建議與限制

優先補上 PowerDetailActivity fallback，保留 Android 詳細資料退路。
暫不更動設定寫入、觀察頻率或 AppOps 值。未進行實機跳轉、設定保存、
AppOps 同步、重開機及 FCM 到達測試。此次僅比較指定類別，未完整分析
所有呼叫端、雲端設定與系統執行環境。
