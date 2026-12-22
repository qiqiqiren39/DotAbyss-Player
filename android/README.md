# Android 端解包验证版

使用 Android SDK 37、Build Tools 36.0.0、JDK 17 和 PowerShell 7.4+。运行 ./android/build.ps1，可通过 -Sdk 指定 SDK。首次构建从 Maven Central 获取 Shizuku API 13.1.5（api、aidl、shared、provider，按 SHA-256 校验）。上游 https://github.com/RikkaApps/Shizuku-API ，Apache-2.0。仅本机测试签名，不能用作发布签名。out 目录不入库，保留本地测试密钥以便覆盖安装。

安装 out/DotAbyss.apk，启动 Shizuku，打开深渊放映室，点击扫描并允许权限。扫描原版和补丁版各自最近的 Addressables 目录，列出已有脚本；Live2D 标记表示同时找到模型和 prefab，并不保证所有播放依赖完整。选中单条后在应用私有目录解包，当前及上一次保留，失败时清理临时产物。不会改写游戏缓存。

仅支持 UnityFS 8、无压缩及 LZ4/LZ4HC、SerializedFile 22 小端格式。单包及其解压数据各限 48 MiB。可提取文本、MOC3、ACB、Unity 动作和纹理原始数据；不含播放、音轨解码或纹理转换。

开发回归：用 javac 编译 src 下除 Main.java 外的类与 tests/Check.java，编译和运行的 classpath 加入 SDK android.jar。运行 org.dotabyss.player.Check，唯一参数为独立临时目录，目录下按游戏包名分目录放 com.unity.addressables 和 UnityCache/Shared 样本。测试会轮换该临时目录中的 current、previous 和 pending，勿指向用户数据。每次测试使用新的临时目录，退出后删除本次样本。
