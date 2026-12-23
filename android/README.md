# LAN Drop · 局域网快传

> **AI 辅助完成声明**：本项目代码、界面与文档由 AI（Claude）辅助生成和编写，人工提出需求、审核与测试。按「现状」（AS IS）提供，详见仓库根目录 [LICENSE](../LICENSE)。

一个纯 Kotlin + Jetpack Compose 写的 Android 局域网文件传输 App。当前界面为上下结构：顶部三个等宽操作按钮、中间大虚线「待发送」暂存框、下方设备区和底部发送按钮；支持深色米白 / 浅色黑灰两套主题，切换时颜色平滑过渡。

> **已构建成功**：JDK 17.0.21 + Gradle 8.9 + Android SDK 35，产物为 `app/build/outputs/apk/debug/app-debug.apk`（约 17 MB，debug 签名）。已通过 `aapt`、`apksigner` 和 Android Lint（0 errors；1 warning：标准自适应图标目录提示）。因当前没有连接真机/模拟器，**尚未做运行时验证**。

---

## 1. 功能

- **待发送暂存区**：可先选多个文件暂存，连上局域网后再选设备发送
- **不联网也能加文件**：断网/无 Wi-Fi 时仍可浏览、清空暂存列表，仅发送按钮置灰
- **自动发现**：UDP 广播，每 2 秒心跳，15 秒无响应自动下线，无需配对
- **设备类型图标**：设备卡片根据机型判断，电脑端（model 含 Windows / 电脑 / macOS / Linux）显示电脑图标，手机显示手机图标
- **热点即局域网**：手机开热点且继续使用移动数据时，热点主机会正常被发现和传输；针对热点屏蔽客户端广播的情况，增加单播回应和 TCP hello 双向兜底
- **系统文件选择**：点「预览本地文件」弹出系统文件选择器，多选后立即加入待发送列表。应用不申请媒体或存储读取权限，只获得本次所选文件的临时访问权
- **接收文件管理**：可查看实际收到的文件、打开、直接保存到系统下载/LanDrop、删除；删除只删文件，传输记录仍保留；文件列表位于固定实线框内，只有框内内容滚动
- **多文件传输**：每个文件独立 TCP 连接，最多 3 路并发
- **实时进度**：百分比、已传/总大小、平滑后的速度，可取消
- **后台接收**：`dataSync` 前台服务 + 通知栏停止按钮
- **传输记录**：显示最近 7 天（最多 500 条），带文件类型图标；右上角可删除全部记录；文件已删除时点击提示「文件已被删除」，提示改为快速浮层
- **双主题**：深色（米白控件）/ 浅色（黑灰控件），650 ms 颜色插值过渡
- **自定义图标**：使用 `素材` 中的蓝色文件 + Wi‑Fi 图标，含 Android 13 单色主题图标

支持 Android ↔ Android，也支持 Android ↔ Windows 桌面版（工作区 `LanDropDesktop/`，使用同一套局域网协议）。暂不支持电脑浏览器访问。

### 特殊文件兜底

- 本地文件大小正常时直发，不复制、不占缓存
- 文件提供器上报的大小与实际不一致时，先复制到 `cacheDir/LanDrop-send`，再按复制体的真实长度重试；能读到的字节里图片本身完整（如华为相册对动态照片只提供静态图，后面跟一小段私有数据）就照常发送，不会把「读不到声明大小」当成失败
- 复制体在发送结束、失败或取消后立即删除；启动时清扫残留；服务运行期间每 30 分钟清理过期/超量缓存
- 只有完全读不出内容、或读到的开头根本不是图片时，才提示先保存到本地

### 连接稳定性

- 发现超时 **15 秒**，短暂丢包不会让设备立刻消失
- 除广播外，每 2 秒还会向网关 `x.x.x.1` 单播发现包，兼容过滤客户端广播的热点
- 改名后立即重新广播并补发 hello；设备 ID 不变，正在传输的文件不会中断
- 设备卡片保持发现顺序，改名不会跳位；已选设备短暂离线会保留选择，回来自动恢复
- 传输期间持有 Wi-Fi 锁和 CPU 唤醒锁，屏幕熄灭时连接更稳

如果仍不稳定：给 LanDrop 关闭电池优化、避免使用开启 AP 隔离的公共 Wi-Fi、让两台设备靠近路由器；部分国产 ROM 深度休眠仍可能切断 Wi-Fi。

---



## 2. UI 设计

### 布局

1. 顶部 Header：品牌、局域网 IP / 状态、记录、设置
2. 操作区：三个等宽按钮，高 56 dp
   - 主按钮「预览本地文件」：弹出系统文件选择器，多选文件加入待发送列表
   - 次按钮「管理接收文件」：查看、打开、直接下载到设定路径、删除已接收文件
   - 副按钮「清空列表」：清空暂存区，无文件时置灰
3. 大虚线框（约占屏幕高度 40%，最小 260 dp / 最大 400 dp）
   - 空状态：文件 + 号图标 +「暂无待发送文件」「点上方按钮添加。」
   - 有文件：顶部「待发送 N 个，共 xx MB」，下面每行是类型图标、文件名、大小、× 移除
4. 附近设备区：设备卡片，点击选中
5. 底部发送按钮：当前活动传输卡片悬浮在按钮上方

### 色板

| 角色 | 深色主题 | 浅色主题 |
|---|---|---|
| 背景 | `#06110F` 深墨绿黑 | `#F8F5EE` 暖白 |
| 主控件（按钮/虚线框） | `#F3EEE2` 米白，文字 `#1A1A15` | `#262522` 黑灰，文字 `#FBF7EE` |
| 面板 | `#0C1C17` | `#FFFFFF` |
| 次文字 | `#93ADA4` | `#6E6A60` |
| 状态绿 | `#35E0B0` | `#1E8E74` |
| 错误 | `#FF7A7A` | `#C13A32` |

- 深色主题保留原来的墨绿黑底色，但主按钮、虚线框、进度条统一切换为米白
- 浅色主题反转为暖白底 + 黑灰控件
- 主题切换在设置中，18 个语义色通过 `animateColorAsState` 以 650 ms `FastOutSlowInEasing` 插值，背景、按钮、文字、边框同时柔和变化
- 虚线框由 Canvas `PathEffect.dashPathEffect(9dp, 7dp)` 绘制，22 dp 圆角
- 设置面板是**预先组合**的自绘底部面板：内容在启动时就完成组合与布局，打开时只做图层位移（弹簧）和遮罩透明度，不在点击时创建弹窗、组合整页或访问文件系统，避免首帧卡顿
- 历史页与接收文件页从右侧滑入（320 ms）、返回时滑出（280 ms）；主页保持组合，返回后滚动位置和暂存状态不丢

---

## 3. 构建

环境要求：

- JDK 17（本机：`C:\Users\21337\Android\jdk-17`）
- Android SDK Platform 35、Build-Tools 35（本机：`C:\Users\21337\Android\sdk`）
- Gradle 8.9（wrapper 已就位，经华为云镜像下载）
- Android Studio Ladybug (2024.2.1)+ 可选，命令行也能构建

Android Studio：

1. **File → Open** 选择 `LanDrop` 文件夹
2. 等待 Gradle Sync
3. 连接手机或启动模拟器 → **Run**
4. 或 **Build → Build APK(s)**，产物在 `app/build/outputs/apk/debug/`

命令行（Git Bash）：

```bash
export JAVA_HOME="C:/Users/21337/Android/jdk-17"
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`local.properties` 已配置：

```properties
sdk.dir=C\:\\Users\\21337\\Android\\sdk
```

本次构建结果：

- `./gradlew assembleDebug` → `BUILD SUCCESSFUL`，编译零警告
- `aapt dump badging` → `com.landrop.app`，versionName `1.2.3`，versionCode 16，minSdk 26，targetSdk 35
- `apksigner verify` → Android Debug 证书，签名有效
- `./gradlew lintDebug` → 0 errors，3 warnings（`mipmap-anydpi-v26`、wakelock 超时、可用空间 API 提示）
- `./gradlew testDebugUnitTest` → 13 tests passed（动态照片与完整图片结构校验）
- 无连接的真机/模拟器，所以尚未安装运行

方便取用的 APK 副本：`C:\Users\21337\Desktop\LanDrop\LanDrop-debug.apk`

### 版本组合

| 组件 | 版本 |
|---|---|
| AGP | 8.7.3 |
| Gradle | 8.9 |
| Kotlin | 2.0.21 |
| Compose BOM | 2024.12.01 |
| compileSdk / targetSdk | 35 |
| minSdk | 26（Android 8.0） |

---

## 4. 使用方式

1. 两台 Android 设备连接**同一 Wi‑Fi**，或其中一台开启**个人热点**，另一台连上；热点主机可以继续使用移动数据
2. 两台都打开 LAN Drop，允许通知权限
3. 点「预览本地文件」弹出系统文件选择器；多选后文件加入暂存，应用不会申请媒体/存储权限
4. 在「附近的设备」里点选接收方
5. 点底部发送按钮；无局域网、无设备或无文件时按钮自动置灰
6. 对方自动接收，文件保存在：
   `Android/data/com.landrop.app/files/Download/LanDrop/`
7. 在「传输记录」里点已接收文件，可调用系统应用打开；记录只显示最近 7 天，带文件类型图标
8. 点「管理接收文件」可以打开、点下载图标直接保存到系统下载/LanDrop，或删除实际收到的文件；删除后记录仍在，点击会提示「文件已被删除」

接收方关闭「允许接收文件」后，发来的文件会被拒绝并提示发送方。

### 热点与移动数据

- 局域网判定改为枚举网络接口（`wlan* / ap* / swlan* / softap* / eth* / rndis* / p2p*`），不再依赖系统当前「活动网络」
- 因此热点主机即使默认网络是蜂窝数据，也会显示 192.168.x.1 并可被热点内设备发现
- 发现包会发往每个接口的子网广播地址，而不只发 255.255.255.255
- 收到发现包后还会向来源 IP 发一个单播回应（带 `reply` 标记，避免循环），绕过部分热点对客户端广播的过滤
- 客户端每 4 秒向已知设备发一个轻量 TCP `hello`，热点主机通过传输端口反向学习客户端；这样即使主机收不到客户端广播，也能在设备列表里看到对方
- 传输 socket 不绑定到具体网络，热点文件传输和移动数据互不影响

---

## 5. 传输协议

**发现（UDP 45888）**：每 2 秒向各网卡广播地址发送：

```json
{"app":"landrop","v":1,"id":"uuid","name":"设备名","model":"Build.MODEL","port":45889}
```

接收方按 `id` 去重，超过 15 秒未刷新即移除。

**传输（TCP 45889）**：一个文件一条连接。

```text
Sender → Receiver:
  {"type":"offer","from":"设备名","name":"文件名","size":12345,"mime":"..."}\n
  <严格 size 字节的原始内容>

Receiver → Sender:
  {"type":"accept"}\n            // 或 {"type":"reject","reason":"..."}\n
  ...接收完成后...
  {"type":"done"}\n
```

- 接收端先写隐藏的 `.<uuid>.part`，收满并 `fsync` 后才改名为正式文件
- 文件名经过路径穿越/控制字符/非法字符清理，重名自动加 `(1)`，UTF-8 字节数截断到 200
- 发送端只有收到最终 `done` 才显示成功

---

## 6. 目录结构

```text
LanDrop/
├─ app/src/main/java/com/landrop/app/
│  ├─ LanDropApplication.kt        # 初始化单例
│  ├─ MainActivity.kt              # 入口 + 前台服务启动
│  ├─ core/
│  │  ├─ LanDropCore.kt            # 状态机：发现/收发/暂存/历史/主题
│  │  ├─ Discovery.kt              # UDP 广播发现
│  │  ├─ TransferServer.kt         # TCP 接收
│  │  ├─ TransferClient.kt         # TCP 发送
│  │  ├─ Protocol.kt               # 端口、报文、逐行读取
│  │  ├─ Files.kt                  # 文件名清理、去重
│  │  ├─ NetworkUtils.kt           # 热点/局域网接口识别、广播地址
│  │  ├─ HistoryStore.kt           # SharedPreferences + JSON
│  │  └─ Models.kt                 # Peer / PendingFile / ReceivedFile / ThemeMode
│  ├─ service/LanDropService.kt    # dataSync 前台服务
│  ├─ ui/
│  │  ├─ LanDropApp.kt             # 根组合：主题/权限/路由/发送
│  │  ├─ HomeScreen.kt             # 三个按钮、虚线暂存框、设备区
│  │  ├─ ReceivedFilesScreen.kt    # 接收文件管理：打开/下载/删除
│  │  ├─ HistoryScreen.kt          # 最近 7 天传输记录 + 类型图标
│  │  ├─ SettingsSheet.kt          # 预组合设置面板、主题开关
│  │  ├─ FileIcons.kt              # 按扩展名/MIME 选类型图标
│  │  ├─ components/Components.kt  # 卡片、状态组件
│  │  ├─ theme/Theme.kt            # 深/浅色板、颜色过渡、背景
│  │  └─ Formatters.kt             # 大小/速度/时间
│  └─ util/
│     ├─ FileOpener.kt             # FileProvider 打开文件
│     └─ ReceivedFileSaver.kt      # 直接保存接收文件到系统下载
└─ app/src/main/res/
   ├─ mipmap-anydpi-v26/ic_launcher.xml   # 自适应图标
   ├─ mipmap-*/ic_launcher.png            # 旧版图标回退
   ├─ drawable-nodpi/ic_launcher_foreground.png
   ├─ drawable/ic_launcher_monochrome.xml # Android 13 主题图标
   └─ drawable/ic_stat_file.xml           # 通知小图标
```

---

## 7. 已知限制

- **无加密、无认证**：同一局域网内任何人都能向本机发起传输，请只在可信网络使用
- **仅 IPv4**，依赖 UDP 广播；企业网络、AP 隔离、部分热点会阻断设备间广播。App 已用单播回应和 TCP hello 兜底，但如果热点主机的运行环境（如虚拟机/兼容层）本身禁止来自客户端的入站连接，App 无法穿透
- 某些热点会隔离客户端之间的通信；此时两端仍可与热点主机互传，但两台客户端之间可能互相发现不了
- **文件选择由系统提供**：初始页面由手机厂商的文件选择器记忆决定，应用无法强制内部「最近」页；如果停在别的目录，在系统选择器里手动点一次「最近」后系统会记住
- 保存路径功能已移除：下载固定保存到系统下载/LanDrop（Android 10+ 通过 MediaStore，不需要存储权限）
- **传输记录只展示最近 7 天**，最多保留 500 条；管理页删除文件不会删除记录
- Android 9 及以下下载会保存到应用专属下载目录
- **不支持目录、断点续传、压缩**；空文件（0 字节）会被拒绝
- 暂存列表保存在进程内；强制结束 App 后会清空（已接收文件和历史记录不受影响）
- **后台受系统限制**：前台服务已声明 `dataSync`，部分国产 ROM 在深度休眠时仍可能切断 Wi‑Fi
- 接收文件在 `Android/data/...` 下，Android 11+ 第三方文件管理器可能无权限访问，建议从 App 记录页打开

后续可加：TLS + 一次性配对码、电脑浏览器上传/下载页、断点续传、二维码配对、整个文件夹发送。