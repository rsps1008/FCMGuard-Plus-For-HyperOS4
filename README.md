<p align="center">
  <a href="README.md"><strong>繁體中文</strong></a> · <a href="README.zh-CN.md">简体中文</a>
</p>

<p align="center">
  <img src="docs/icon-fcmguard-plus.svg" width="180" alt="FCM Guard+ 圖示" />
</p>

# FCM Guard+ for HyperOS

**為中國版 HyperOS 設計的 FCM 背景防護工具。** 透過保留小米系統的 GMS 免限制項目，以及管理部分 Aurogon 規則，降低 Google Play 服務背景凍結造成推播延遲或中斷的機會。

[下載最新版本](https://github.com/rsps1008/FCMGuard-HyperOS/releases/latest) · [查看研究報告](docs/powerkeeper-os3-os4-fcm-investigation.md)

> 本工具不能保證每個 App 的通知都即時送達。推播還會受接收 App 自身的自啟動、電池策略、網路及 HyperOS 背景政策影響。

## 專案方向

FCM Guard+ 是獨立的 Android App，重點是以一般 App 可用的系統設定權限，維護 GMS 的重要背景設定，並提供可選的 HyperOS 4 夜間防護及 Aurogon 管理功能。核心 GMS 白名單修復不依賴 Root、常駐 ADB 或 Shizuku。

本專案採取保守的維護方式：保留設定中原有的其他套件、不在狀態正常時重複寫入、將各項防護分開開關，並在可行時讀回設定確認結果。小米私有設定和廣播屬於廠商介面，功能會隨 ROM 版本而異。

## 功能

- **Google Play 服務免限制保護**：檢查 `Settings.System.MILLET_NO_RESTRICT_APP`，確保 `com.google.android.gms` 在清單中並保留其他項目；實際修復或手動喚醒時會一併送出小米解凍輔助廣播與 `GCM_RECONNECT` 重連請求。另可將 Google 定位記錄加入小米省電白名單，關閉選項不會移除既有項目。
- **自動保護**：監聽目標設定的變更，並提供 30 分鐘的進程內檢查。建議保留低優先度常駐通知。靜默模式的背景與開機啟動可能受 Android 8 以上限制，HyperOS 也可能停止服務。
- **Aurogon FCM 防護**：選擇性管理 `Settings.Global.aurogon_enable` 中的 FCM 廣播規則，掃描符合條件的 FCM App，保留非本功能管理的既有規則，並在系統已設定 `broadcastctrl:false`（全域停用廣播限制）時不覆寫該旗標。需另外取得 `WRITE_SECURE_SETTINGS`；自動授權設定會在 App 內清楚引導。
- **Aurogon 鬧鐘防護**：管理 `Settings.System.cloud_aurogon_alarm_allow_list`。同步時納入 GMS、符合條件的 FCM App，並保留 ROM 內建的三個套件與其他既有項目；可還原為只含內建項目的預設清單。
- 手動同步 Aurogon 規則或鬧鐘清單時，程式不會主動將頁面捲回先前位置。 清除規則會保留自動同步開關，後續同步可能重新加入規則。
- 儲存、修復與喚醒結果會以提示訊息顯示。Shizuku 操作失敗時可開啟並複製詳細訊息。
- **HyperOS 4 夜間防護（實驗性）**：管理 `com.miui.game.allowlist` 中與 GMS 有關的項目，降低特定中國版 HyperOS 4 夜間凍結路徑影響的機會。此設定可能全天有效，且會增加背景活動；停用時會依記錄的項目所有權清理。
- **FCM App 助手**：依 FCM/GCM manifest 接收元件尋找可能使用 FCM 的 App，唯讀標示處於 `FLAG_STOPPED`（強制停止，FCM 無法喚醒）的應用，並在 ROM 允許時唯讀顯示 Xiaomi 自啟動狀態。無法確認時會顯示未知，不會猜測。
- **可選 Shizuku 控制與權限檢查**：使用者明確授權後，可透過 Shizuku 修改個別 App 的 Xiaomi 自啟動項目（相容缺少 `10053` 的 ROM 並寫入設定持久化）或單鍵解除 `FLAG_STOPPED` 狀態；若偵測到未開啟小米「USB 偵錯（安全設定）」，會顯示提示並提供前往開發人員選項的捷徑。一般掃描仍為唯讀。
- **Google 地圖時間軸復原（需 Shizuku）**：提供可選的每 24 小時排程或手動執行，透過暫時調整顯示密度與重啟 GMS 復原中國版 ROM 上的地圖時間軸，並可選擇性切換數位助理一併修復 Gemini；也可單獨立即執行助理切換修復。時間軸卡片可選擇保護 Google 定位紀錄（`com.google.android.gms.location.history`）。
- 首頁以簡短摘要說明功能。自動保護、Aurogon、鬧鐘與時間軸卡片可展開詳細說明，進階設定預設收合。
- **首頁卡片排序**：可在排序頁面拖曳調整功能卡片順序；省電說明、外觀與關於資訊固定在頁面底部。
- **輕量監控**：設定變更監聽採防抖處理；週期檢查在 App 進程內執行，不使用重複精確鬧鐘或 WakeLock。

省電策略快捷入口會依序嘗試小米省電設定、SecurityCenter 電池詳細頁與 Android 應用程式詳細資料。不同 ROM 的入口可能有所差異。

## 開始使用

「權限管理」卡片會顯示三項授權狀態與用途。若只使用核心 GMS 白名單修復，授予 `WRITE_SETTINGS` 即可。Aurogon FCM 規則與時間軸復原設定使用 `WRITE_SECURE_SETTINGS`，時間軸監控在 Shizuku 不可用時可用 `DUMP` 讀取程序退出紀錄。後兩項可在卡片中透過 Shizuku 明確授權。

1. 從 [GitHub Releases](https://github.com/rsps1008/FCMGuard-HyperOS/releases/latest) 下載並安裝 APK。
2. 在系統設定中允許 FCM Guard+「修改系統設定」，再按「立即修復」確認 GMS 已在免限制清單中。
3. 開啟「自動保護」。如果狀態卡提示 FCM Guard+ 受省電限制或自啟動未完全開啟，可點選對應按鈕前往系統設定。請將省電策略設為「無限制」並開啟自啟動。無法讀取自啟動狀態時，不會顯示自啟動警告。
4. 只啟用你需要的 Aurogon、夜間防護或時間軸復原功能。Aurogon FCM 規則需先完成卡片中的權限設定；鬧鐘清單與夜間防護則需「修改系統設定」權限。
5. 若只有單一 App 收訊延遲，另外檢查該 App 在 HyperOS 的自啟動、電池限制及通知設定。

FCM Guard+ 的應用程式 ID 為 `com.rsps1008.fcmguard`。Android 會把不同應用程式 ID 視為不同 App，因此舊版權限和 App 內設定不會自動移轉。若要移除舊版，先關閉舊版夜間防護並完成其清理程序。

## 各項設定的作用

| 設定 | 管理內容 | 權限與範圍 |
|---|---|---|
| `MILLET_NO_RESTRICT_APP` | 將 Google Play 服務保留在小米免限制清單；Location History 可選 | 使用者授予「修改系統設定」；Location History 預設關閉，關閉時保留清單中既有項目 |
| `aurogon_enable` | Aurogon FCM 廣播規則 | 需要 `WRITE_SECURE_SETTINGS`；只更新本功能管理的規則 |
| `cloud_aurogon_alarm_allow_list` | Aurogon 凍結期間暫存鬧鐘的允許清單 | 使用者授予「修改系統設定」；此清單本身不阻止 App 凍結 |
| `com.miui.game.allowlist` | 特定 HyperOS 4 夜間 GMS 防凍結路徑 | 使用者授予「修改系統設定」；實驗性、ROM 限定 |

「鬧鐘防護」只影響 Aurogon 是否在 App 凍結時暫存其鬧鐘，不代表防止凍結，也不會繞過 WakePath。`aurogon_enable` 的廣播規則則影響相應 FCM 廣播能否依小米規則送往 App；這和 GMS 的 `MILLET_NO_RESTRICT_APP` 是不同設定。

## 時間軸修復（Google 地圖，選用功能）

時間軸修復預設關閉。這些操作會停止並重新啟動 Google Play 服務，因此可能短暫中斷推播；它們是針對地圖時間軸的復原嘗試，不代表每次執行都能修好時間軸。

### 排程與 Shizuku 修復

開啟時間軸排程後，WorkManager 會從所選時間附近開始每 24 小時嘗試一次。Android 與 HyperOS 的省電策略可能延後執行，這不是精確鬧鐘。排程需要正在執行且已授權的 Shizuku，並使用主要 Android 使用者。排程關閉時仍可按「立即執行修復 (Shizuku)」手動啟動。

修復流程會先保存原始顯示密度，再暫時把最小寬度調為 640 dp，停止 Google 地圖與 Google Play 服務，重新啟動 Google Play 服務並開啟地圖。完成後會嘗試還原並驗證原始密度。若無法確認還原，卡片及通知會保留密度還原入口。成功流程只會在已啟用 FCM 自動保護時送出一次 FCM 喚醒請求。

卡片另有數位助理切換選項，可選一個已安裝的非 Google 助理，於重啟前暫時切換，再切回 Google 助理。也可單獨按「立即執行修復助理」，只修復助理角色，不調整密度、不重啟 GMS，也不開啟地圖。

### 無障礙手動備援

「立即執行修復（無障礙）」是另一條明確由使用者啟動的備援流程。它透過系統設定頁面停止 Maps 與 GMS，並需要 WRITE_SECURE_SETTINGS、亮屏及解鎖。使用者按下修復後，若權限已授予，App 會保留其他已啟用的無障礙服務，自動啟用自己的服務並等待服務連線，再開始操作系統頁面。ROM、系統語言與版本差異可能使頁面辨識失敗；若離開 Maps 或鎖定螢幕，流程會中止並嘗試還原密度。

「修復後自動關閉無障礙服務」預設關閉。開啟後，服務會在修復完成或中止後呼叫 disableSelf()。下次使用者再次按下修復時，App 會在 WRITE_SECURE_SETTINGS 允許下重新啟用服務，無須手動進入無障礙設定。若權限未授予、系統拒絕寫入或密度狀態無法驗證，畫面會提示處理方式，未確認的密度還原仍會保留重試入口。

### GMS 重啟監控

可選的 GMS 重啟監控在保護服務執行期間約每 30 分鐘檢查一次。它只表示 GMS 主程序重新啟動，不代表時間軸一定故障。螢幕關閉或鎖定且 Shizuku 可用時，監控會嘗試自動修復；其他情況會留待手動操作並提供通知。首次檢查、手機重開機及本 App 自己造成的 GMS 重啟會用來建立基準。

首次啟用監控時會透過 Shizuku 授予 DUMP，以便 Shizuku 不可用或綁定失敗時讀取 Android 的 GMS 程序結束紀錄。結束紀錄可能有限或無法讀取。自動修復失敗後會等待六小時再試。通知可手動修復或忽略，通知渠道可獨立管理。

## HyperOS 3 與 HyperOS 4 研究

本專案附有根據兩份使用者提供的 `miui-services.jar`、PowerKeeper 相關分析與裝置觀察整理的[研究報告](docs/powerkeeper-os3-os4-fcm-investigation.md)。目前的分析顯示，OS3 與 OS4 的背景限制路徑並不完全相同；部分 HyperOS 4 版本另有夜間凍結 GMS 的程式路徑。靜態程式碼只能說明 ROM 中存在相關機制，不能單獨證明特定手機某次漏訊息就是該路徑所致。

報告也整理使用者實測條件、`miui.os.Build` 區域判定線索、Aurogon 設定差異及證據限制。ROM 樣本位於 [`docs/rom-samples/miui-services/`](docs/rom-samples/miui-services/)。結果只適用於所分析的版本，其他中國版／國際版 ROM 可能不同。

### 原專案與上游研究致謝

本專案由 [ReedGAOOO/FCMGuard-HyperOS](https://github.com/ReedGAOOO/FCMGuard-HyperOS) 延續而來，感謝 ReedGAOOO 建立並開源原始 FCMGuard 專案，提供本專案持續維護與開發的起點。目前版本由本專案維護者繼續更新。

感謝 [dingwen07/hyperos-fcm-fix](https://github.com/dingwen07/hyperos-fcm-fix) 公開其 HyperOS GMS／FCM／Greezer 實機調查與系統程式分析。該專案的研究記錄了 GMS 被 Greezer 凍結的路徑、`MILLET_NO_RESTRICT_APP` 的作用邊界，以及 HyperOS 4 夜間凍結的相關證據，為本專案進一步比較 ROM 行為提供重要參考。

FCM Guard+ 是另一個獨立實作，功能範圍、權限策略與程式碼均自行維護；本專案引用其公開研究作為技術參考，沒有把對方的程式碼當成本專案程式碼。請一併閱讀[上游調查文件](https://github.com/dingwen07/hyperos-fcm-fix/blob/main/docs/xiaomi-hyperos-gms-fcm-greezer-investigation.md)、[`MILLET_NO_RESTRICT_APP` 重寫機制調查](https://github.com/dingwen07/hyperos-fcm-fix/blob/main/docs/xiaomi-millet-no-restrict-app-rewrite-investigation.md)與[HyperOS 4 夜間調查](https://github.com/dingwen07/hyperos-fcm-fix/blob/main/docs/xiaomi-hyperos4-nighttime-fcm-investigation.md)。

目前專案功能已從 [dingwen07/hyperos-fcm-fix](https://github.com/dingwen07/hyperos-fcm-fix/commit/fe594239b01ba4b67d60da764683cadd13e5d287)（`fe594239b01ba4b67d60da764683cadd13e5d287`，`v0.3.1` tag）與 [ReedGAOOO/FCMGuard-HyperOS](https://github.com/ReedGAOOO/FCMGuard-HyperOS/commit/399af21591c90cfc2c9d5439eb2d3e6471f5013a)（`399af21591c90cfc2c9d5439eb2d3e6471f5013a`，`v2.0.1` tag）同步更新。

## 權限與隱私

核心白名單修復、鬧鐘允許清單與夜間防護使用使用者授予的「修改系統設定」能力。Aurogon FCM 規則需額外 `WRITE_SECURE_SETTINGS`。自啟動修改是可選功能，需明確授權 Shizuku；不會由 App 自行開啟 USB 或無線除錯。

核心功能不需要 Root。選用的時間軸無障礙備援僅在使用者明確啟動修復後讀取系統設定頁面。FCM Guard+ 不使用 VPN、懸浮視窗、裝置管理員、帳號讀取或網路流量擷取，也不要求 `QUERY_ALL_PACKAGES`。App 掃描使用受限的套件可見性查詢。

## 支援與限制

- 需要 Android 6.0（API 23）或更新版本，以及已安裝且可正常使用的 Google Play 服務。
- 主要針對 Xiaomi／Redmi／POCO 中國版 HyperOS；不同機型、系統版本及 PowerKeeper 版本可能有不同結果。
- `MILLET_NO_RESTRICT_APP`、Aurogon 規則、鬧鐘清單及夜間策略均為小米私有介面，系統更新可能改變其格式或行為。
- 自動修復仰賴 FCM Guard+ 進程能執行。省電策略、強制停止、廠商背景限制或系統排程都可能中斷服務。
- 寫入成功或讀回一致只代表設定值符合預期，不等於已驗證系統解除凍結、FCM socket 持續連線，或接收 App 已顯示通知。
- 夜間防護仍屬實驗性；需以目標手機的實際 ROM、長時間熄屏與推播測試驗證耗電及效果。

## 建置

使用 Android Studio 或在 Windows 環境以 JDK 21 建置。專案保留 `targetSdk 22` 以相容小米私有設定的使用者授權路徑；建置時出現 `minSdk 23` 高於 `targetSdk 22` 的警告是目前設定的結果。

```powershell
python tools/check_layout_profiles.py
.\gradlew.bat :app:assembleDebug
```

## 授權

本專案採 MIT License，詳見 [LICENSE](LICENSE)。
