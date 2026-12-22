# Android 端播放验证版 0.7.1

运行环境：Android 11 以上 ARM64。无线调试使用 Android 系统配对，连接固定到本机回环地址。不再安装或调用 Shizuku。Android 10 没有此配对入口。

1. 手机连接 Wi-Fi，点「首次配对」，允许通知。Android 17 及以上还需允许本地网络发现。
2. 在开发者选项中开启无线调试，点「使用配对码配对设备」。保留系统弹窗，下拉通知栏，点「输入配对码」回复六位数字。无需分屏或填写端口。
3. 点成功通知返回播放器，自动连接并扫描。以后开启无线调试后点「连接本机并扫描游戏缓存」即可。配对密钥保存在 Android Keystore。撤销授权或卸载后需重新配对。
4. 仅通过系统 NSD 解析本机公布的配对与连接服务。配对发现等待两分钟；没看到横幅时可下拉通知栏。超时后从播放器重新开始。
5. 扫描原版与补丁版各自最新的 Addressables 索引。点击单条剧情，在应用私有目录解包。Live2D 标记仅表示模型与 prefab 存在。完成后可关闭无线调试；可从系统已配对设备中移除 DotAbyss。

6. 导入后进入横屏全屏播放页，支持左右横握，长对白可上下滑动，点画面或下句推进，上句回退，拖动进度条跳转。首次静音，点静音开启语音。长按模型画面隐藏对白和控件，轻点恢复。自动播放按字数留出阅读时间，有声时至少等到本句语音时长结束后再推进。返回首页可直接打开最近两次导入，进度按剧情编号保存。

画幅按钮依次切换「原生 / 适配 / 铺满 / 完整」，自动记忆。原生模式按 2712×1220 真机同一 CG 的多帧比对结果，居中取 1920 宽的画面，上下随屏幕比例裁切。适配参考原版 level2 的 UICanvas（1920×1080，Expand），对已知 2176×1696 模型按居中参考框估算取景，其他尺寸回退完整显示。铺满会裁切，完整可能留边。其他机型与剧情相机的动态变焦尚未实测。

支持 message、l2dmessage、l2dshow、l2dhide、cleanall、l2dmotion、asyncl2dmotion 的对白和动作快照。按手机样本的 Unity 布局解析内嵌动作、独立 fade 和 ASTC 纹理。模型通过仅允许应用本地资源的 WebView 加载。角色语音由 vgmstream 在内存中解码，缓存一条 PCM（上限 24 MiB）。尚未移植分支跳转、完整指令时序、背景、特效、BGM、BGV、音效和双语切换。脚本缺少模型时进入文字模式。

仅支持 UnityFS 8、无压缩及 LZ4/LZ4HC、SerializedFile 22 小端格式。单包及解压数据分别限 48 MiB。仅保留当前和一次历史解包，重复解包同条不留副本。提取文本、MOC3、ACB、Unity 动作和纹理数据。

## 开发

使用 Android SDK 37、Build Tools 36.0.0、NDK 28.2.13676358、CMake 3.22.1、JDK 17、PowerShell 7.4+。按根目录 BUILD.md 准备 vendor 的三个 JS 文件（也可用 -Vendor 传入目录绝对路径）。运行 ./android/build.ps1，可通过 -Sdk 指定 SDK。out 目录不入库，保留本机测试密钥供覆盖安装，不能用作发布签名。仅保留当前及一个旧 APK。

构建脚本固定依赖 URL 和 SHA-256：libadb-android 3.1.1、spake2-android 2.2.1、Conscrypt Android 2.5.3、Bouncy Castle 1.81。第三方源代码与许可见 https://github.com/MuntashirAkon/libadb-android 、https://github.com/MuntashirAkon/spake2-java 、https://github.com/google/conscrypt 和 https://github.com/bcgit/bc-java 。

用 javac 编译 src 下 CacheAccess、Importer、UnityBundle 以及 tests/Check.java，运行 org.dotabyss.player.Check，唯一参数为独立临时目录，按游戏包名分目录放 com.unity.addressables 和 UnityCache/Shared 样本。测试会轮换该临时目录中的 current、previous 和 pending，勿指向用户数据。每次测试使用新临时目录，退出后删除本次样本。


native.ps1 固定 vgmstream 提交和 texture2ddecoder 1.0.6 的源码包哈希。首次构建下载并编译，后续复用 out/native。许可随 APK 的 assets/vgmstream.txt、texture2ddecoder.txt 和 THIRD_PARTY.md 提供。应用不含游戏素材。

对白测试：在仓库根目录运行以下命令。

~~~powershell
javac -encoding UTF-8 --release 11 -d android/out/check android/src/Dialogue.java android/tests/DialogueCheck.java
java -cp android/out/check org.dotabyss.player.DialogueCheck
node --check android/web/stage.js
~~~
