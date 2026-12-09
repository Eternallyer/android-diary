# 一页日记

一款 Android 离线日记。可以写作、编辑和删除日记，记录心情，并通过标题或正文搜索。日记按创建时间倒序显示，日记内容保存在设备上的应用私有数据库。

## 安装体验版

将 `build/one-page-diary-1.0-debug.apk` 传到 Android 8.0 或更新版本的设备上安装。

## 从源码构建

准备 JDK 17 和 Android SDK Platform 36，并设置 `JAVA_HOME` 和 `ANDROID_HOME`。在 Android Studio 中打开项目，也可以在项目根目录用 Gradle Wrapper 构建。

- Windows PowerShell 运行 `./gradlew.bat :app:assembleDebug`。
- macOS 或 Linux 运行 `sh ./gradlew :app:assembleDebug`。

Gradle 将调试包写入 `app/build/outputs/apk/debug/app-debug.apk`。
