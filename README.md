# 黑曜浏览器（Android 15 / arm64-v8a）

一个使用 Android 系统 WebView 的轻量 Android 浏览器工程。首页快捷收藏、标签页、页内查找、分享、下载图片和 Google Lens 以图搜图均由原生界面提供。

## 功能

- compileSdk/targetSdk 35，面向 Android 15；minSdk 23。
- 通过 NDK abiFilters 和仅构建 arm64-v8a 的原生标记库，将 APK 限定为 arm64-v8a。
- 使用设备上的 Android System WebView，不内置 Chromium。
- 黑色应用界面、白色文字；支持 WebView 算法深色模式。
- 地址栏回车导航；普通文本默认使用 Google 搜索。
- 长按地址栏收藏当前网址；首页长按收藏卡片可删除；收藏列表可增加。
- 默认收藏 Google、Gemini、ChatGPT、X、Instagram、Pixiv。
- 底部页内查找、标签列表、新标签页、分享；网页区域左右滑动切换标签。
- 网页长按菜单提供新标签页、后台打开、分享；图片菜单额外提供保存图片和 Google Lens。

## 构建

用 Android Studio 打开项目，安装 Android SDK Platform 35、Build Tools 35.0.0、NDK 27.0.12077973 和 CMake 3.22.1，然后运行 `assembleDebug`。GitHub Actions 会在推送到 main 后自动构建并上传可安装的 `app-debug.apk`。
