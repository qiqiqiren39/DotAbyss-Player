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
