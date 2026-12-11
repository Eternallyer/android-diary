# 一页日记

一款 Android 离线日记。可以写作、编辑和删除日记，记录心情，并通过标题或正文搜索。日记按创建时间倒序显示，日记内容保存在设备上的应用私有数据库。

## 安装体验版

将 `build/one-page-diary-1.1-debug.apk` 传到 Android 8.0 或更新版本的设备上安装。
1.1 体验版可与 1.0 同时安装，各自保留独立的日记数据。

## 保存和导入

在首页打开「日记文件」。选「保存 ZIP 到本地」可指定保存位置。选「保存到百度网盘」可将 ZIP 交给系统分享面板。如果面板里没有百度网盘，先把 ZIP 保存到「下载」，再在百度网盘内选择上传。

「导入 ZIP 或 Word」可以还原本应用导出的 ZIP，也支持导入其他 ZIP 里的 TXT、Markdown、DOCX 和 Word 97–2003 的 DOC，或直接选择这些文件。外部文档按文件名创建日记并读取正文。还原日记备份时保留原标题、正文、日期和心情，已存在的相同日记会跳过。

## 从源码构建

准备 JDK 17 和 Android SDK Platform 36，并设置 `JAVA_HOME` 和 `ANDROID_HOME`。在 Android Studio 中打开项目，也可以在项目根目录用 Gradle Wrapper 构建。

- Windows PowerShell 运行 `./gradlew.bat :app:assembleDebug`。
- macOS 或 Linux 运行 `sh ./gradlew :app:assembleDebug`。

Gradle 将调试包写入 `app/build/outputs/apk/debug/app-debug.apk`。
