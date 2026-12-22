# Windows x64 构建

仓库仅含源码。使用 v1.0.0 Release 作为运行依赖基线，用 PowerShell 的 Get-FileHash 对照 SHA256SUMS.txt，再将压缩包内的 vendor、tools/runtime、tools/lib、tools/vgm 四个目录原样复制到源码树对应位置。无需导入游戏或运行向导。

运行环境为 CPython 3.13.3 x64 嵌入版，python313._pth 同时包含 .. 和 ../lib。主要依赖 UnityPy 1.25.4、Pillow 13.0.0、imageio-ffmpeg 0.8.2。其余版本见 tools/lib 下各 dist-info/METADATA。渲染及音频组件见 THIRD_PARTY.md，以同版本 Release 文件为准。

在源码根目录用 PowerShell 编译并打包：

~~~powershell
& "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /target:winexe /reference:System.Windows.Forms.dll /out:启动播放器.exe tools\Launcher.cs
if ($LASTEXITCODE) { throw '编译失败' }
.\tools\runtime\python.exe -B -X utf8 tools\package.py
~~~

打包器校验 ZIP 并打印 SHA256。可在脚本名后传入已有输出目录。仅使用干净依赖目录，发布前核对文件清单。更新版本时同步修改打包器版本号和下载说明。

## v2 资源与测试

资源库的发布入口是 library.json。store/records 保存剧情清单与缩略图，store/assets 按 SHA-256 去重。模型与动作在进入场景时读取，场景语音逐轨解码。data 是按脚本依赖生成的公共素材，locale 是可离线使用的翻译快照。不要将工作目录整体压缩分发。

本地可选挂载：在 userdata/packs.json 填写 {"folder":"D:/MyPacks"}，重启后读取其中的 .dapack，不会自动清理。需要迁移历史库时，单独运行 tools/migrate.py 备份根目录 新建包目录，输入库应包含索引、公共素材与历史剧情。迁移工具与测试不在发行白名单内。

在已导入的便携版根目录，用内置 Python 加 -B 运行源码目录 tests/recovery.py（需要游戏缓存）或 tests/integrity.py（需要挂载历史库）。tests/benchmark.py 的参数是待测播放器根目录，用同一组剧情测单进程冷导入。浏览器验收需要 Edge 与 playwright-core，设置 PLAYWRIGHT_PATH 指向模块目录，用 node 运行 tests/playback.cjs，参数 public、private 或 old；数量断言对应本次快照。
