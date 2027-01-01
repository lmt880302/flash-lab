# FLASH LAB 2.0

## v2.0.1

- 修復照片匯入：選圖後複製到 App 私有空間（權限不再失效）、HEIC/WEBP 解碼備援（ImageDecoder）、相簿改文件選擇器、讀取失敗明確提示
- 新 Logo：光圈＋閃電，adaptive icon＋各密度圖示＋圓形與單色主題圖示
- 文案精簡：濾鏡短名 RICOH / FUJIFILM / CCD / Y2K / SOFT / NIGHT，工具改「補光」
- 補光品質：美顏平滑、膚色提亮、高光光暈、色彩鮮活，Auto 預設更討喜

DIGITAL CAMERA FLASH EDITOR — 復古數位相機直打閃光燈照片編輯 App

原生 Android（Kotlin + Jetpack Compose + Material 3），最低 Android 10（API 29）。
無登入、無雲端、無網路需求，也不需要任何系統權限，所有處理在本機完成。

## 功能

### 閃光燈引擎與濾鏡

不是色彩遮罩或整張提亮。引擎逐像素模擬直打閃光燈：亮度與局部對比分析、
主體遮罩估計、前景提亮（距離衰減 + 依原始亮度控制強度）、背景相對壓暗、
高光軟膝壓縮（rolloff）保留皮膚細節，各濾鏡再套用獨立的色彩曲線、飽和、
色溫、顆粒、銳化與暗角。

濾鏡：RICOH FLASH / FUJIFILM FLASH / CCD CLASSIC / Y2K FLASH / SOFT FLASH / NIGHT FLASH

### 編輯

- Photo Picker 匯入（JPG / JPEG / PNG / HEIC，平台解碼器），EXIF 方向自動校正
- 即時預覽（降採樣處理避免 OOM），匯出以原始解析度重新處理
- 滑桿：Flash Intensity、Filter Strength、Exposure、Contrast、Saturation、
  Temperature、Highlights、Shadows、Sharpness、Grain、Vignette
- 長按預覽比較原圖、Undo、Reset
- 裁切比例（Original / 1:1 / 4:5 / 3:4 / 9:16 / 16:9 / 3:2，中央裁切）、90 度旋轉
- 局部修復筆刷（spot heal，見下方限制說明）

### 專案、預設與工作階段（2.0 新增）

- 專案：把原圖來源、完整編輯狀態與縮圖存成本機專案，可重新開啟、複製、刪除
- 預設（Preset）：把編輯狀態存成命名預設，套用到任何照片
- 工作階段還原：App 重新開啟時自動還原上次編輯中的照片與狀態
- 以上全部存在 App 私有儲存空間（Room 資料庫 + SharedPreferences），不外傳

### 匯出

- 透過 MediaStore 存入相簿 `Pictures/FLASH LAB`，API 29+ 不需要儲存權限
- 格式：JPG / PNG / HEIC；JPG 與 HEIC 品質可調
- EXIF 保留開關：複製日期、相機、GPS、曝光參數等標籤（方向與尺寸會改寫為輸出圖的實際值）
- 匯出進度回報

## 架構

單一 Activity、單模組（`:app`），依職責分包：

| 套件 | 職責 |
| --- | --- |
| `com.lo.flashlab.engine` | 純 Kotlin 影像引擎：閃光燈模型、濾鏡參數、修復筆刷。不依賴 Android UI，可單元測試 |
| `com.lo.flashlab.ui` | Jetpack Compose 畫面與互動狀態 |
| `com.lo.flashlab.data` | Room 專案/預設儲存、工作階段、MediaStore 匯出、圖片解碼（降採樣、EXIF 方向、縮圖） |
| `com.lo.flashlab.MainActivity` | 進入點，組裝 UI 與資料層 |

編輯狀態以 JSON 字串形式存入資料庫，資料層不解析其內容，狀態格式由 UI/引擎擁有。
預覽以背景執行緒非同步處理降採樣後的圖片；匯出時才以全解析度重新運算。

## 誠實的限制

- **主體遮罩不是 ML 分割**：遮罩以傳統影像處理估計（中央加權、局部亮度與對比分析），
  沒有使用 ML Kit 或任何神經網路模型。主體不在中央、與背景亮度接近、或場景複雜時，
  遮罩可能不準，閃光效果會跟著打折。這是刻意的取捨：換取完全離線、APK 小、
  無模型下載與授權問題。
- **修復筆刷是 inpainting-lite**：以周圍像素的擴散/填補近似修復，適合小瑕疵與小面積污點；
  大面積或跨越複雜紋理、邊緣的修復會糊掉或留下痕跡。
- **不支援物件移除**：沒有生成式填補，無法把人物或大型物件「消失」並合理重建背景。
- **預覽是 CPU 運算，不是 GPU shader**：預覽在降採樣圖片上以 CPU 非同步計算，
  因此預覽解析度低於原圖、滑桿反應速度取決於裝置 CPU；匯出結果以全解析度重算，
  細節（尤其顆粒與銳化）會與預覽略有差異。
- **HEIC 依裝置而定**：HEIC 解碼與編碼都靠裝置平台的 HEVC 編解碼器。
  多數 API 29+ 裝置可解碼，但編碼器不保證存在；匯出 HEIC 失敗時會自動改存 JPG
  （檔名副檔名為 `.jpg`）。部分 HEIC 檔案也可能無法在特定裝置上開啟。
- **EXIF 保留僅限 JPG/PNG 輸出**，且只複製常用標籤；HEIC 輸出不寫入 EXIF。
- 專案記錄的是原圖的 Photo Picker URI；若原圖被刪除或權限失效，專案將無法重新開啟原圖
  （編輯狀態與縮圖仍保留）。

## 建置

需求：JDK 17、Android SDK 35（compileSdk 35、minSdk 29）。

```bash
./gradlew assembleDebug     # debug APK
./gradlew testDebugUnitTest # 單元測試
```

或以 Android Studio 開啟專案直接執行。GitHub Actions：push 到 main 跑單元測試 +
建置 debug APK；打 `v*` tag 發布 Release APK。

主要相依：Jetpack Compose（BOM 2024.12.01）、Material 3、Room 2.6.1（KSP）、
AndroidX ExifInterface、Kotlin Coroutines。KSP 版本需與 Kotlin 版本對齊
（目前 Kotlin 2.0.21 / KSP 2.0.21-1.0.27），升級 Kotlin 時要一起升。

## 測試

`app/src/test/.../FlashEngineTest.kt`：衰減模型、高光壓縮、閃光增益、六濾鏡參數相異、
主體提亮大於邊角、強度 0 還原原圖、滑桿變換、顆粒確定性等。

## 授權

本專案未附開源授權條款，保留所有權利。
第三方相依套件（AndroidX / Jetpack Compose / Room / Kotlin / Coroutines）皆為
Apache License 2.0，條款見各套件官方文件。
