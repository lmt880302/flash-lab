# FLASH LAB

DIGITAL CAMERA FLASH EDITOR — 復古數位相機直打閃光燈照片編輯 App

原生 Android（Kotlin + Jetpack Compose + Material 3），最低 Android 10（API 29）。
無登入、無雲端、無網路需求，所有處理在本機完成。

## 閃光燈引擎

不是色彩遮罩或整張提亮。引擎逐像素模擬直打閃光燈：

1. 亮度與局部對比分析（模糊背景估計）
2. 主體遮罩：中央加權 + 局部亮度分割，估計主體與背景差異
3. 前景閃光提亮：距離衰減模型（中心強、邊緣弱）+ 依原始亮度控制強度（暗部前景吃光多、亮部少）
4. 背景相對主體壓暗
5. 高光軟膝壓縮（rolloff），控制溢出、保留皮膚細節（膚色偵測調整閃光色溫）
6. 各相機獨立色彩曲線、飽和、色溫、顆粒、銳化、暗角
7. Flash Intensity 與 Filter Strength 可調

## 濾鏡

RICOH FLASH / FUJIFILM FLASH / CCD CLASSIC / Y2K FLASH / SOFT FLASH / NIGHT FLASH
每個濾鏡有獨立參數（閃光功率、衰減、背景壓暗、對比曲線、飽和、色溫、高光膝點、顆粒、銳化、膚色暖度、暗角）。

## 功能

- Photo Picker 匯入（JPG / JPEG / PNG / HEIC，平台解碼器）
- 即時預覽（縮圖處理避免 OOM），匯出以原始解析度重新處理
- 滑桿：Flash Intensity、Filter Strength、Exposure、Contrast、Saturation、Temperature、Highlights、Shadows、Sharpness、Grain、Vignette
- 長按預覽比較原圖、Undo、Reset
- 裁切比例（Original / 1:1 / 4:5 / 3:4 / 9:16 / 16:9 / 3:2，中央裁切）、90 度旋轉
- 匯出 JPEG 品質 90–100 可選、EXIF 保留開關（日期/相機/GPS/曝光參數）
- EXIF 方向自動校正
- Recent Edits：保存最近編輯設定，點選還原

## 建置

GitHub Actions：push 到 main 跑單元測試 + 建置 debug APK；打 `v*` tag 發布 Release APK。
本機：Android Studio 開啟專案，或 `./gradlew assembleDebug`（需 JDK 17、Android SDK 35）。

## 測試

`app/src/test/.../FlashEngineTest.kt`：衰減模型、高光壓縮、閃光增益、六濾鏡參數相異、主體提亮大於邊角、強度 0 還原原圖、滑桿變換、顆粒確定性等 12 項。
