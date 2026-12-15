# 深渊放映室 · DotAbyss Player

Windows x64 本地剧情播放器。使用已安装的 PC 游戏缓存导入剧情，支持 Live2D、角色检索、收藏、断点续播、中日文切换和增量更新。

**[下载最新版](https://github.com/qiqiqiren39/DotAbyss-Player/releases/latest)** · [使用说明](使用说明.md) · [构建说明](BUILD.md) · [第三方组件](THIRD_PARTY.md)

1. 在 PC 游戏内完成「一括ダウンロード」，退出游戏。
2. 下载 Release 中的 win64.zip（不是 Source code），完整解压到可写目录，预留至少 8 GiB。
3. 双击「启动播放器.exe」，确认游戏目录，点击「开始导入」。完成后进入播放器。

需要 Edge 或 Chrome。便携版已包含运行环境，不包含游戏资源、汉化词库或用户数据。首次导入可离线进行；联网更新会同步上游汉化，缺译时显示日文。

游戏更新后完成批量下载，再运行「更新资源.cmd」。升级播放器时退出程序，备份 userdata，覆盖程序文件，保留 data、data_r18_all、library.json、reports 和 userdata。

空格或右方向键推进，左方向键回退，Ctrl 快进，F 全屏，H 隐藏界面，M 切换动态马赛克，Esc 返回。
