# AGENTS.md

## 專案摘要
- 專案名稱：`TaiwanBarcodeFloating`
- 這是一個 Android 單一 `app` 模組專案。
- 主要功能：
  - 以前景服務顯示可拖曳的懸浮視窗
  - 產生並顯示載具條碼
  - 提供 widget 顯示盡量填滿可用高度的條碼、可開關的載具號碼文字、以及複製載具號碼；未設定載具時會顯示提示
  - 小工具可從「桌面小工具 → 照片與版面」加入單張照片或省電輪播。所有小工具共用設定，依各桌面提供的尺寸排版。照片可逐張調整取景，載具可使用共用排版或設定單張例外。
  - 「照片」頁集中新增、移除、排序及恢復純載具。恢復純載具會保留照片清單，移除照片並套用才會刪除 App 的本機副本。「輪播」頁只控制是否自動換圖和間隔。
  - 純載具為預設。使用照片時保持白底條碼與留白，照片背景、條碼與左側 App 捷徑各自處理點擊。
  - 設定頁提供隱私權政策入口，交由系統瀏覽器開啟專案網站
  - 透過主畫面調整載具號碼、透明度與 widget 點擊行為；支援從桌面圖示長按捷徑直接進入設定主頁
  - 可設定非第一次從桌面開啟 APP 時，直接顯示漂浮載具或顯示設定頁面
  - widget 點擊可直接開啟漂浮視窗、複製載具號碼，或開啟使用者選定的其他 App，不再導向主畫面
     - 可選擇在 widget 左側顯示使用者指定的 App 圖示；圖示點擊會獨立開啟該 App，條碼與文字區域則維持另外設定的點擊行為
     - 複製載具號碼只會寫入剪貼簿並透過獨立的透明 Activity 顯示 Toast，完成後回到桌面，不會開啟可見的主畫面
     - Android 13+ 的通知權限只影響前景服務通知，不影響 widget 複製的 Toast 回饋

## 主要檔案位置
- `app/src/main/java/com/rsps1008/floatingcarrier/MainActivity.kt`
  - 主設定畫面、Overlay 權限提示、啟動浮窗服務
- `app/src/main/java/com/rsps1008/floatingcarrier/CarrierPrefs.kt`
  - SharedPreferences 檔案與設定 key/選項值集中定義
- `app/src/main/java/com/rsps1008/floatingcarrier/FloatingViewService.kt`
  - 懸浮視窗的顯示、拖曳、收合、條碼刷新與關閉行為
- `app/src/main/java/com/rsps1008/floatingcarrier/CarrierBarcodeGenerator.kt`
  - 載具條碼生成邏輯
- `app/src/main/java/com/rsps1008/floatingcarrier/CarrierWidgetProvider.kt`
  - App Widget 更新、左側指定 App 圖示與獨立點擊行為、指定 App 開啟、複製載具號碼
- `WidgetPhotoActivity.kt`、`WidgetPhotoPreview.kt` 管理選圖、預覽與套用前的草稿。透過系統挑選器匯入照片縮圖到私有排除備份目錄，照片 ID、焦點、排版和點擊設定使用原本的 SharedPreferences。
- `WidgetPhotoRemoteViews.kt`、`WidgetPhotoLayout.kt` 依照桌面尺寸配置照片和載具卡。`WidgetPhotoRotation.kt` 使用一份 WorkManager 排程，停用、單張或移除最後一個小工具時取消排程。
- `app/src/main/AndroidManifest.xml`
  - 權限、Activity、Service、Widget 註冊
- `app/src/main/res/`
  - 版面、樣式、字串、圖片與 widget 資源
- `docs/`
  - GitHub Pages 首頁、隱私政策、MIT License 與自訂網域設定
- `PRIVACY_POLICY.md` / `LICENSE`
  - 根目錄可直接閱讀的隱私政策與 MIT 授權全文

## 修改原則
- 先維持現有行為，再做局部調整，避免不必要的大改動。
- 若需求只指向特定畫面或元件，優先只改那個區域，不要順手改無關模組。
- 涉及儲存設定時，優先沿用既有的 `SharedPreferences` 與現有 key 命名。
- 改動浮窗、widget 或權限流程時，要特別注意：
  - Overlay 權限是否仍能順利進入
  - 前景服務是否仍能啟動與停止
  - widget 開啟漂浮視窗需經由 `CarrierWidgetProvider` 廣播，再以 `startForegroundService()` 啟動前景服務
  - widget 複製載具需經由透明 `WidgetCopyActivity` 顯示 Toast，不使用通知列回饋
  - widget 點擊與複製流程是否正常
  - widget 選定的 App 被卸載或無 launcher 入口時，是否安全回退至漂浮視窗
- 新增或調整 UI 時，盡量保持現有專案的 Android View/XML 寫法與視覺語言一致。
  - 指定 widget 點擊 App 的清單應保有名稱／套件名稱搜尋，避免使用者只能逐項滑動。

## 驗證方式
- 設定頁使用 AndroidX 無邊框視窗，Android 14 以下設定透明系統列，內容避開系統列、螢幕缺口與輸入法。
- 載具條碼使用 ZXing core 產生；加入掃描套件時須檢查合併後的 Manifest 是否引入方向限制。
- 發行版僅啟用 R8 程式碼與資源縮減，保留原名稱並停用額外程式碼最佳化，使用 `.\gradlew.bat bundleRelease` 驗證。
- 建置使用 JDK 21、Gradle Wrapper 9.6.1 與 AGP 9.4.1。Android Studio 的 Gradle JDK 也須指向已安裝的 JDK 21。使用 `GRADLE_LOCAL_JAVA_HOME` 時，路徑由專案本機的 `.gradle/config.properties` 設定。
- 使用 AGP 內建 Kotlin，根目錄 `build.gradle` 的 buildscript 將 KGP 指定為 2.4.20，與 app 的 stdlib 版本一致；不要再套用 `kotlin-android`。
- Java/Kotlin JVM target 為 21；compileSdk / targetSdk 為 36，minSdk 為 26。`core-ktx` 使用 1.17.0，以維持 compileSdk 36 相容性。
- UI 使用 View/XML，未使用 Compose，不啟用 Compose build feature 或 compiler plugin。
- 主要驗證命令：
  - `$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.10'`（依本機安裝路徑調整）
  - `.\gradlew.bat assembleDebug`
- 若修改 Kotlin/Android 核心邏輯，建議再確認：
  - 專案可正常編譯
  - App 啟動後可顯示主畫面
  - 允許 Overlay 後可正常啟動浮窗
  - Widget 更新、點擊、複製行為正常
  - 在支援的桌面確認 4×1、5×1、6×1 與 6×4，掃描最窄版的條碼，並確認照片輪播換圖時載具例外排版及點擊區同步更新。
  - `WidgetPhotoRenderTest` 用 ZXing 驗證各尺寸的條碼。`WidgetPhotoRotationTest` 請在沒有綁定桌面小工具的測試使用者執行，避免干擾現有桌面。
- 若改到資源檔或版面，還要留意：
  - `AndroidManifest.xml` 的宣告是否同步
  - `res/layout` 與 `res/values` 的引用是否對應正確

## 後續維護規則
- 只要之後有人要求「修改專案」或「詢問這個專案的問題」，都應先閱讀這份 `AGENTS.md`，並在必要時同步更新。
- 當下列內容有變更時，請一併更新本檔：
  - 專案結構
  - 主要功能流程
  - 建置或驗證指令
  - 權限、服務、widget 或儲存規則
  - 命名慣例或重要行為
- 若新增新模組、新流程或新的操作限制，請補充到對應段落，避免文件落後於程式碼。

## 協作備註
- 回答問題時，優先根據這個專案的實際程式碼與目前檔案內容，不要用泛用模板猜測。
- 若發現這份文件與程式碼不一致，請以程式碼為準，並回頭更新此檔。
