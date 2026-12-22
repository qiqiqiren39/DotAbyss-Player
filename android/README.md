# Android 端解包验证版 0.3

运行环境：Android 11 以上 ARM64。无线调试使用 Android 系统配对，连接固定到本机回环地址。不再安装或调用 Shizuku。Android 10 没有此配对入口。

1. 手机连接 Wi-Fi，点「首次配对」，允许通知。Android 17 及以上还需允许本地网络发现。
2. 在开发者选项中开启无线调试，点「使用配对码配对设备」。保留系统弹窗，下拉通知栏，点「输入配对码」回复六位数字。无需分屏或填写端口。
3. 点成功通知返回播放器，自动连接并扫描。以后开启无线调试后点「连接本机并扫描游戏缓存」即可。配对密钥保存在 Android Keystore。撤销授权或卸载后需重新配对。
4. 仅通过系统 NSD 解析本机公布的配对与连接服务。配对发现等待两分钟；没看到横幅时可下拉通知栏。超时后从播放器重新开始。
5. 扫描原版与补丁版各自最新的 Addressables 索引。点击单条剧情，在应用私有目录解包。Live2D 标记仅表示模型与 prefab 存在。完成后可关闭无线调试；可从系统已配对设备中移除 DotAbyss。

仅支持 UnityFS 8、无压缩及 LZ4/LZ4HC、SerializedFile 22 小端格式。单包及解压数据分别限 48 MiB。仅保留当前和一次历史解包，重复解包同条不留副本。提取文本、MOC3、ACB、Unity 动作和纹理数据；尚无播放、音轨解码或纹理转换。

## 开发

使用 Android SDK 37、Build Tools 36.0.0、JDK 17、PowerShell 7.4+。运行 ./android/build.ps1，可通过 -Sdk 指定 SDK。out 目录不入库，保留本机测试密钥供覆盖安装，不能用作发布签名。仅保留当前及一个旧 APK。

构建脚本固定依赖 URL 和 SHA-256：libadb-android 3.1.1、spake2-android 2.2.1、Conscrypt Android 2.5.3、Bouncy Castle 1.81。第三方源代码与许可见 https://github.com/MuntashirAkon/libadb-android 、https://github.com/MuntashirAkon/spake2-java 、https://github.com/google/conscrypt 和 https://github.com/bcgit/bc-java 。

用 javac 编译 src 下 CacheAccess、Importer、UnityBundle 以及 tests/Check.java，运行 org.dotabyss.player.Check，唯一参数为独立临时目录，按游戏包名分目录放 com.unity.addressables 和 UnityCache/Shared 样本。测试会轮换该临时目录中的 current、previous 和 pending，勿指向用户数据。每次测试使用新临时目录，退出后删除本次样本。
