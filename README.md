# 本地音乐 · MusicPlayer

一个用 Kotlin、Jetpack Compose 和 AndroidX Media3 构建的 Android 本地音乐播放器。可以导入自己的音频，也可以直接播放应用内置的三首试听曲。

## 下载与安装

[下载 musicplayer.apk（v1.0）](https://github.com/userytyl/musicplayer/raw/refs/heads/main/downloads/musicplayer.apk)

需要 Android 12（API 31）或更高版本。在手机上打开下载的 APK，按系统提示完成安装。

## 功能

- 导入多个音频文件或整个文件夹，导入的音乐保存在应用的私有存储中。
- 创建歌单、调整播放队列，并使用顺序、随机或循环播放。支持后台播放和系统媒体控制。
- 显示封面、同步歌词和逐字歌词。可以在线搜索并补齐缺少的歌词和封面。
- 在播放器中切换音效，预设包括超重低音、Live 超现场和 360° 环绕。

## 从源码构建

使用 Android Studio 打开仓库根目录，配置 Android SDK 37 和 JDK 25，然后同步 Gradle。也可以在仓库根目录运行 Gradle Wrapper。

```sh
./gradlew :app:assembleRelease
```

Windows 使用 `gradlew.bat :app:assembleRelease`。生成的 APK 位于 `app/build/outputs/apk/release/`，安装前需用自己的密钥签名。
