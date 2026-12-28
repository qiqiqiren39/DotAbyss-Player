# 深渊放映室 · DotAbyss Player

**[Android 1.1.1 下载](https://github.com/qiqiqiren39/DotAbyss-Player/releases/tag/android-v1.1.1)** · [安卓使用及构建说明](android/README.md)

Android 11 及以上 ARM64 设备可通过本机无线调试一键导入已下载的游戏缓存。导入后可离线播放、按角色连播、管理收藏、同步上游中文和迁移整库。

## Windows

Windows x64 本地剧情播放器。使用已安装的 PC 游戏缓存导入剧情，支持 Live2D、角色检索、收藏、断点续播、中日文切换和增量更新。

**[下载最新版](https://github.com/qiqiqiren39/DotAbyss-Player/releases/latest)** · [使用说明](使用说明.md) · [构建说明](BUILD.md) · [第三方组件](THIRD_PARTY.md)

1. 在 PC 游戏内完成「一括ダウンロード」，退出游戏。
2. 下载 Release 中的 win64.zip（不是 Source code），完整解压到可写目录，预留至少 8 GiB。
3. 双击「启动播放器.exe」，确认游戏目录，点击「开始导入」。完成后进入播放器。

需要 Edge 或 Chrome。便携版已包含运行环境，不包含游戏资源、汉化词库或用户数据。首次导入可离线进行；联网更新会同步上游汉化，缺译时显示日文。

游戏更新后完成批量下载，再运行「更新资源.cmd」。升级至 v2 请解压到新目录，只复制旧版 userdata，再从游戏重新导入。确认进度、收藏与播放正常后再处理旧目录。

v2 按角色、章节和剧情索引游戏目录。store 按 SHA-256 保存脚本、模型、动作及场景音频的原始 Bundle，进入场景时读取模型和动作，语音按轨解码。data 保存脚本引用的公共素材，locale 保存本地译文。

空格或右方向键推进，左方向键回退，Ctrl 快进，F 全屏，H 隐藏界面，M 切换动态马赛克，Esc 返回。
