# Windows x64 构建

仓库仅含源码。使用 v1.0.0 Release 作为运行依赖基线，用 PowerShell 的 Get-FileHash 对照 SHA256SUMS.txt，再将压缩包内的 vendor、tools/runtime、tools/lib、tools/vgm 四个目录原样复制到源码树对应位置。构建时无需扫描游戏或导入剧情。

运行环境为 CPython 3.13.3 x64 嵌入版，python313._pth 同时包含 .. 和 ../lib。主要依赖 UnityPy 1.25.4、Pillow 13.0.0、imageio-ffmpeg 0.8.2。其余版本见 tools/lib 下各 dist-info/METADATA。渲染及音频组件见 THIRD_PARTY.md，以同版本 Release 文件为准。

在源码根目录用 PowerShell 编译并打包：

~~~powershell
& "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /target:winexe /reference:System.Windows.Forms.dll /out:启动播放器.exe tools\Launcher.cs
if ($LASTEXITCODE) { throw '编译失败' }
.\tools\runtime\python.exe -B -X utf8 tools\package.py
~~~

打包器校验 ZIP 并打印 SHA256。可在脚本名后传入已有输出目录。仅使用干净依赖目录，发布前核对文件清单。更新版本时同步修改打包器版本号和下载说明。

## Windows v3 存储与测试

运行时路径统一由 tools/paths.py 解析。PlayerData/offline/library.json 沿用 v2 索引格式并新增公共素材映射，原子提交该索引后剧情才可见。更新公共文件按内容分版本存储。PlayerData/locale 保存字幕，PlayerData/userdata 保存用户状态。发行包采用白名单，不要压缩工作目录。

已有 v2 安装可在本地开发环境运行 tools/upgrade_v2.py 旧目录 新目录。目标目录不能已有 PlayerData。工具使用同级运行依赖，复制数据、校验公共素材并生成可迁移索引，无需扫描游戏。迁移工具和测试不进入发行包。

在独立便携版副本中运行测试。内嵌 Python 使用 -B -X utf8，浏览器使用 Edge 及 playwright-core，可设置 PLAYWRIGHT_PATH 为模块目录。测试脚本路径均指向源码仓库。

- tests/verify_offline.py 只读检查当前离线记录、原包摘要、已登记的公共素材、封面和字幕，适合验收后核对任意数量的已保存剧情。它不扫描游戏。完整的历史包检查另用 tests/integrity.py。
- tests/delete.cjs 会删除测试库中的全部游戏剧情及其独立字幕。只在带有 test-only.flag 的独立副本中运行，使用迁移后的完整测试快照，核对筛选、取消、共享封面、包保护和重新加载。
- tests/playback.cjs 接受 public 或 private 参数，测试既有快照的离线播放。
- tests/catalogs.cjs、tests/persistence.cjs 和 tests/recovery.py 仅在有 test-only.flag 文件的测试目录执行，会扫描游戏、写入并损坏再修复测试数据。需要本机游戏和本地中文快照，先执行 catalogs.cjs。
- tests/benchmark.py 的参数为另一套 v3 程序目录，使用同一组剧情测单进程归档。
