# Android 端播放验证版 0.24.0

运行环境：Android 11 以上 ARM64。无线调试使用 Android 系统配对，连接固定到本机回环地址。不再安装或调用 Shizuku。Android 10 没有此配对入口。

1. 手机连接 Wi-Fi，点「首次配对」，允许通知。Android 17 及以上还需允许本地网络发现。
2. 在开发者选项中开启无线调试，点「使用配对码配对设备」。保留系统弹窗，下拉通知栏，点「输入配对码」回复六位数字。无需分屏或填写端口。
3. 点成功通知返回播放器，自动连接并扫描。以后开启无线调试后点「连接本机并扫描游戏缓存」即可。配对密钥保存在 Android Keystore。撤销授权或卸载后需重新配对。
4. 仅通过系统 NSD 解析本机公布的配对与连接服务。配对发现等待两分钟；没看到横幅时可下拉通知栏。超时后从播放器重新开始。
5. 从当前用户的已安装应用中查找 /sdcard/Android/data/<包名>/files/ 下同时存在 com.unity.addressables 和 UnityCache/Shared 的目录。按最新数字命名的 .bin 索引匹配 hmr_ 剧情包及已缓存的 __data，不依赖特定包名。按包名切换来源，优先恢复上次选择的来源，找不到时显示脚本最多的版本，不跨版本拼包。按编号前六位归类角色、前十位分章，支持按中日文角色名、别名或部分编号搜索，点搜索词后可清除搜索；可勾选「仅 Live2D」。切换来源保留本次筛选。缩略图按需从本机缓存读取，仅在内存保留最近 24 张。点击章节内的分段按钮，在应用私有目录解包。Live2D 标记仅表示模型与 prefab 存在。完成后可关闭无线调试；可从系统已配对设备中移除 DotAbyss。

6. 扫描后点「全部 ▾」切换全部、收藏、最近观看，可叠加搜索或仅 Live2D。长按分段按钮，或播放时在「更多」里收藏或取消收藏。最近观看按打开时间倒序，旧版无时间的记录排在后面。收藏和进度按剧情编号跨来源共享，不增加解包保留数；列表仅显示当前来源可导入的条目。分段下方显示当前句/总句数，旧记录重新播放后补齐总句数。

7. 导入后进入横屏全屏播放页，支持左右横握，长对白可上下滑动，点画面或下句推进，上句回退，拖动进度条跳转。首次静音，点静音开启语音。长按模型画面隐藏对白和控件，轻点恢复。自动播放按字数留出阅读时间，有声时至少等到本句语音时长结束后再推进。返回首页可直接打开最近两次导入，进度按剧情编号保存。

长按「下句」快进，松手定位。长按画面隐藏全部界面，或从「更多」仅隐藏对白。「更多」可调整四路音量、主角名、字号、对白区高度、面板不透明度、进度条和动态马赛克。详见[播放验收清单](播放验收清单.md)。

「更多」可切换中文（默认）、日文或双语，调整三档自动速度，查看对白记录并跳转、重播本句语音或从头播放。中文和双语模式打开剧情时，先显示缓存，再后台检查 LocaleHub 简中清单。仅在缺少译文或版本变化时从上游下载当前剧情的 novels/hmr_<编号>.json，按上游版本摘要校验，通过后刷新当前句，不重播。同一进程内自动检查复用 10 分钟内的版本清单。点「更多 → 同步上游中文」可立即重新检查。重新导入最近两段中的任一段会保留对应译文，重新读取时校验版本摘要。联网请求仅需清单和剧情编号，不上传台词。译文随最近两段剧情轮换，无需 PC 词库。按原文逐句匹配，优先使用上游译文，其次使用导入时从游戏补丁缓存取得的 zh_Hans.json，仍缺译时显示原文。

画幅按钮在「原生 / 完整」间切换，自动记忆。旧版「适配」「铺满」回退到「原生」。原生以 2712×1220 真机同一 CG 的多帧比对为基准：对 2176×1696 模型居中取宽 1920，4:3 到 20:9 随比例调整可见高度；更宽的屏幕保留至少 864 高度，向两侧扩展。接近方形或特别宽的窗口可能留边。完整等比显示整个模型，未知尺寸也按完整显示。其他比例为适配策略，尚未逐机比对原版。

支持 message、l2dmessage、messagetextcenter、messagetextunder、l2dshow、l2dhide、cleanall、l2dmotion、asyncl2dmotion 的对白和动作快照。顺序播放时依次执行两句之间的 wait（固定等待）和 waitorclick（轻点跳过当前等待），回退和拖动直接定位。从头播放包含片头等待，末句后执行片尾，结束后可重读。支持标签跳转并限制循环；具名角色或叠加图按标签等待、跳到终点或停止在当前值，不影响其他轨道；无标签或 ALL 作用于整组。首次播放等待背景、立绘及特效解码结束后统一启动计时。按脚本秒数播放句内延迟动作，同一时刻的动作一起生效。手动切句取消旧计时，跳转按前文动作的最终状态还原。自动播放至少等到本句最后一次动作触发后半秒。按手机样本的 Unity 布局解析内嵌动作、独立 fade 和 ASTC 纹理。模型通过仅允许应用本地资源的 WebView 加载。角色语音和 BGV 分别缓存一条 PCM（每条上限 24 MiB），BGM 流式播放，音效最多同时播放三条。

背景按脚本平移、独立缩放和虚化，镜头对背景、立绘和 Live2D 一起推拉，字幕和控件固定。支持黑白淡入淡出、颜色渐变和旧画面叠化；按需读取手机缓存中 Tra 规则贴图，以灰度阈值处理淡入、淡出与叠化，缺图时退回普通淡化。虚化使用降采样，兼容 Android 10 起的设备。叠化只保留一张上限 2 兆像素的内存快照，不写入磁盘。顺播可跳过转场，回退和拖动直接恢复目标状态。从第二句起续播时直接恢复保存的对白和画面。

普通剧情按脚本导入背景、立绘包、表情特效和音频。支持 22 种 CharaEmo 特效，按角色锚点、预制体层级与片段时长显示，按 Unity 动画路径绑定 StreamedClip 曲线，逐帧采样位置、旋转、缩放、显隐和透明度；无法识别的片段回退为静态图层淡入淡出。回退或拖动进度时不重播特效。升级后请从扫描列表重新点选旧剧情，以补齐新资源。立绘按角色位置、缩放、透明度和表情快照绘制，恢复图集裁剪偏移。同时支持共用图集和分开存储的身体、表情纹理，每个在场角色最多解码 8 兆像素。支持 FrontContent 姿势图层、移动、缩放、淡入淡出及点头、跳跃、摇头等动作。独立 Jump、Shake 指令支持角色定向、正负位移、重复与延迟；抖动使用固定轨迹，和 PC 版一样最多持续 1.8 秒。顺播按等待段延续过渡，定位时直接显示最终姿态；延迟表情和姿势按时间点依次应用。重复导入当前剧情时保留另一条历史记录。缺少公共资源时仍可阅读对白。支持叠加图移动和横纵缩放、角色调色、层级和聚焦。角色遮罩支持左右裁剪、延时和持续时间。放射线使用原资源三档参数在 Canvas 上重绘，波形、震动和转场软边与原版着色器可能有差异。

仅支持 UnityFS 8、无压缩及 LZ4/LZ4HC、SerializedFile 22 小端格式。单包及解压数据分别限 48 MiB。仅保留当前和一次历史解包，重复解包同条不留副本。提取文本、MOC3、ACB、Unity 动作和纹理数据。

## 导入与离线复用

- 从列表点选时核对包名、剧情编号、剧情包版本、脚本引用的公共资源版本、本地字幕内容以及解包文件名和长度。命中当前或上次解包时直接播放对应目录，不搬动两条记录。独立的上游字幕仍由播放器同步。
- 核对依据是最近一次扫描；游戏新增下载后请重新扫描。旧版解包、缺件后补齐、可用公共包导入失败、输出文件丢失或长度变化时重新导入。文件长度检查不能识别等长损坏。
- 导入时显示剧情包和公共资源进度。点「取消」后等待当前文件处理完成，保留原有离线记录；进入最终保存后不再取消。异常退出后重新启动会清理未完成的暂存并尝试恢复上次可用剧情。
- 抽检：连续从列表打开同一条，第二次应显示复用；选择其他条目后取消，确认原有两条离线记录仍可打开。

## 资源管理与抽检

- 打开「资源管理」，未连接时也能查看离线解包大小和设备剩余可用空间。旧版解包没有记录来源，重新导入时才会写入包名。
- 扫描后再次打开，按安装包比较本地脚本数和目录中有脚本的剧情数。点来源查看缺件编号。主列表按来源切换，仅允许导入已有脚本的剧情；在游戏内补下后重新扫描。
- 模型齐备要求预制体和模型同时存在。语音、背景语音分别按目录声明统计。同一条剧情可能缺多项。仅核对目录和缓存文件的对应关系，不验证包内容、公共背景、立绘、音乐或上游字幕。
- 「清上次」仅清除上次剧情，「清全部」还会清除当前剧情和中断导入留下的暂存目录。两者均需二次确认；取消后两条离线入口应保持原样。不会清除游戏目录、收藏、进度或配对。CacheCheck 使用独立临时目录测试清理范围及三种下载状态。

## 开发

使用 Android SDK 37、Build Tools 36.0.0、NDK 28.2.13676358、CMake 3.22.1、JDK 17、PowerShell 7.4+。按根目录 BUILD.md 准备 vendor 的三个 JS 文件（也可用 -Vendor 传入目录绝对路径）。若 vendor 的同级目录有 PC 播放器的 library.json，构建时仅提取 characterNames 和 speakerNames 名称索引；缺失时显示角色编号。运行 ./android/build.ps1，可通过 -Sdk 指定 SDK。out 目录不入库，保留本机测试密钥供覆盖安装，不能用作发布签名。仅保留当前及一个旧 APK。

构建脚本固定依赖 URL 和 SHA-256：libadb-android 3.1.1、spake2-android 2.2.1、Conscrypt Android 2.5.3、Bouncy Castle 1.81。第三方源代码与许可见 https://github.com/MuntashirAkon/libadb-android 、https://github.com/MuntashirAkon/spake2-java 、https://github.com/google/conscrypt 和 https://github.com/bcgit/bc-java 。

用 javac 编译 src 下 CacheAccess、Importer、UnityBundle 以及 tests/Check.java，运行 org.dotabyss.player.Check，唯一参数为独立临时目录，按游戏包名分目录放 com.unity.addressables 和 UnityCache/Shared 样本。测试会轮换该临时目录中的 current、previous 和 pending，勿指向用户数据。每次测试使用新临时目录，退出后删除本次样本。


native.ps1 固定 vgmstream 提交和 texture2ddecoder 1.0.6 的源码包哈希。首次构建下载并编译，后续复用 out/native。许可随 APK 的 assets/vgmstream.txt、texture2ddecoder.txt 和 THIRD_PARTY.md 提供。应用不含游戏素材。

缓存轮换和对白测试：在仓库根目录运行以下命令。

~~~powershell
javac -encoding UTF-8 --release 11 -d android/out/check android/src/CacheAccess.java android/src/UnityBundle.java android/src/Importer.java android/tests/CacheCheck.java
java -cp android/out/check org.dotabyss.player.CacheCheck
javac -encoding UTF-8 --release 11 -d android/out/check android/src/Dialogue.java android/src/Scenery.java android/tests/DialogueCheck.java
java -cp android/out/check org.dotabyss.player.DialogueCheck
javac -encoding UTF-8 --release 11 -d android/out/check android/src/UnityBundle.java android/src/Portrait.java android/src/EmotionClip.java android/tests/EmotionCheck.java
# 用二进制标准输入传入单个 Android 表情包，检查 151 个采样时刻，勿用文本管道。
java -cp android/out/check org.dotabyss.player.EmotionCheck
node --check android/web/stage.js
~~~
