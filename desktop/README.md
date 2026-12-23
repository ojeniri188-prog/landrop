# LAN Drop 桌面版

> **AI 辅助完成声明**：本项目代码、界面与文档由 AI（Claude）辅助生成和编写，人工提出需求、审核与测试。按「现状」（AS IS）提供，详见仓库根目录 [LICENSE](../LICENSE)。

LAN Drop 的 Windows 桌面客户端，与 Android 版**使用同一套局域网协议**：同一 Wi-Fi / 热点下自动互相发现，可以直接收发文件，不需要扫码、配对或经过互联网。

界面沿用手机版的深色米白 / 浅色黑灰双主题、虚线暂存框和设备卡片，并针对桌面补上了拖放、多选、文件夹展开和资源管理器集成。

![深色首页](screenshots/home-dark.png)

---

## 1. 与手机版互通

| 项目 | 手机版 | 桌面版 |
|---|---|---|
| 发现 | UDP 45888 广播，2 秒心跳，15 秒超时 | 相同 |
| 传输 | TCP 45889，一个文件一条连接 | 相同 |
| 协议 | JSON 行 + 原始字节 | 相同 |
| 接收确认 | 收满并 fsync 后回 `done` | 相同 |
| 热点兜底 | 单播回应 + TCP hello | 相同 |
| 设备名 | `Build.MODEL` | 电脑名（可在设置里改） |
| 接收目录 | `Android/data/com.landrop.app/files/Download/LanDrop/` | `%USERPROFILE%\Downloads\LanDrop\`（默认，设置中可改） |

桌面端在手机上显示为「电脑名 + Windows 11 电脑」，手机在桌面端显示为「设备名 + 机型」。

**已验证**：协议层 5 个自动化测试全部通过，覆盖双向握手、208 KB 文件逐字节一致、路径穿越清理和 `readLine` 不吃掉首字节；UI 层用模拟手机完成了「选设备 → 加文件 → 发送」全流程，对端收到的字节与源文件完全一致。

尚未完成：与真实 vivo S7 的端到端联调（当前 `adb devices` 没有连接设备）。

---

## 2. 功能

- **拖放**：把文件或整个文件夹拖进「待发送」虚线框即可暂存，拖到框内时边框和底色会高亮；拖到窗口其他位置同样有效，文件夹会递归展开
- **多选添加**：`添加文件` 打开系统文件选择器，支持多选
- **设备发现**：自动列出同一局域网内打开着 LAN Drop 的手机/电脑，秒级刷新
- **发送**：3 路并发，显示百分比、已传/总大小、平滑速度，可取消
- **接收**：默认开启；关闭后手机会收到「对方已关闭接收」
- **接收文件管理**：列表位于固定实线框内，只有框内滚动；支持打开、在资源管理器中定位、删除（带确认）
- **保存位置可改**：设置里选择任意可写文件夹，之后接收的文件写入新位置；旧文件留在原目录
- **传输记录**：最近 7 天、最多 500 条，可一键清空；点击已接收文件直接打开
- **双主题**：默认浅色，可切换深色；颜色过渡缩短为 400 ms，选择会保存
- **设置面板轻量化**：去掉大阴影、缩短进出动画，减少中低端设备的掉帧
- **设备名**：默认取 `COMPUTERNAME`，可改成「客厅电脑」之类
- **单实例**：重复启动时提示已运行，避免两个进程抢端口

---

## 3. 运行

打包好的文件在 `LanDropDesktop\release\`：

| 文件 | 大小 | 说明 |
|---|---|---|
| `LanDrop-1.0.9-setup.exe` | 96,724,480 B | 安装版，按用户安装，带开始菜单/桌面快捷方式 |
| `LanDrop-1.0.9-portable.zip` | 95,054,894 B | 绿色版，解压即用 |

SHA-256：

```text
91d43dad77d381b7bbe42078cd9865482895f3536bddd4c24365c73a9ffdbbdd  LanDrop-1.0.9-setup.exe
fbb728930b154caa0981703b76dba6f7d45131d3b8dfdbfc41ca51e1f10f093f  LanDrop-1.0.9-portable.zip
```

### 安装版

双击 `LanDrop-1.0.9-setup.exe`，按提示选择安装位置即可。安装在当前用户下，不需要管理员权限（装到 `%LOCALAPPDATA%\LanDrop`）。

安装包没有代码签名，Windows SmartScreen 可能提示「已保护你的电脑」，点「更多信息 → 仍要运行」。

### 绿色版

解压 `LanDrop-1.0.9-portable.zip`，双击里面的 `LanDrop\LanDrop.exe`。整个文件夹要一起保留，内含精简 JRE（解压后约 155 MB），不能只拿单个 exe。

也可以直接运行源码构建目录里的程序，或使用工作区根目录的 `启动 LanDrop 桌面版.bat`：

```text
LanDropDesktop\build\compose\binaries\main\app\LanDrop\LanDrop.exe
```

### 首次启动与防火墙

程序启动时会自动检查 Windows 防火墙：

- 如果存在取消过首次弹窗留下的 Block 规则，或缺少放行规则，会**自动弹一次 UAC**
- 点「是」后自动删除 Block，仅为 LanDrop.exe 放行 UDP 45888 / TCP 45889
- 之后每次启动直接打开，不再弹 UAC

不需要手动跑脚本。装在别的电脑上，第一次启动也是这个流程。

检查成功后会在 `%APPDATA%\LanDrop\firewall.ok` 写入标记，**之后每次启动直接打开，不再运行 PowerShell、不再检查、不再弹 UAC**。只有第一次会有一下。

如果之后手动删除了防火墙规则，需要删除这个标记文件，或重新运行「允许防火墙」脚本，程序才会重新检查。

绿色版 zip 的 `LanDrop\` 目录里也带了 `允许防火墙（LAN Drop 桌面版）.bat`，作为自动检查失败时的手动兜底；它会把自身旁边的 `LanDrop.exe` 作为目标。 放行成功且标记不存在时，它会顺手写入 `firewall.ok`；标记已存在则保持不动。


第一次监听端口时 Windows 会弹出防火墙提示，需要点「允许」，否则手机能看见电脑但发不过来。

如果不想允许「公用网络」，以管理员身份运行工作区根目录的：

```text
允许防火墙（LAN Drop 桌面版）.bat
```

它只给**专用网络**放行 UDP 45888 和 TCP 45889，不开放公用网络。

### 从源码运行

```bash
cd LanDropDesktop
export JAVA_HOME="C:/Users/21337/Android/jdk-17"
./gradlew run
```

---

### 卸载与恢复

安装包的卸载程序只会删除程序文件和快捷方式，**不会**清理 LanDrop 添加的防火墙规则和 App 数据。请使用 release 里的：

- `卸载 LanDrop.bat`（双击，UAC 点「是」）

一个脚本完成全部清理：

1. 关闭正在运行的 LanDrop
2. 只删除 LanDrop 相关的防火墙规则（包括 Windows 生成的 Block 规则），不碰其他任何防火墙项
3. 删除 `%APPDATA%\LanDrop`（设置、历史、锁文件）
4. 删除 `Downloads\LanDrop`（**接收的文件，永久删除，请先备份**）
5. 删除工作区的 `LAN Drop 桌面版.lnk`
6. 检测到安装版就调用官方卸载程序；绿色版会在窗口关闭后自动删除程序目录

运行后**不需要任何输入**，自动完成全部清理。取消 UAC 则不会做任何修改。

## 4. 构建

环境：JDK 17、Gradle 8.9（wrapper 已就位）、Compose Multiplatform 1.7.3 / Kotlin 2.0.21。

```bash
./gradlew createDistributable   # 绿色版目录
./gradlew packageExe            # EXE 安装包
```

产物：

- `build/compose/binaries/main/app/LanDrop/` —— 绿色版目录
- `build/compose/binaries/main/exe/LanDrop-1.0.9.exe` —— 安装包

`release/` 里的两个文件就是「安装包改名 + 绿色版目录打成 zip」，重新打包后复制/压缩覆盖即可。

本机（GitHub 直连不通）的一个坑：Compose 插件打包 Windows 时会从 GitHub 下载 WiX，即使只做 app-image 也会触发。已经准备好了本地 WiX：

```bash
export WIX_PATH="C:\\Users\\21337\\Apps\\wix311"
./gradlew createDistributable -Pcompose.desktop.application.downloadWix=false
```

WiX 3.11 解压在 `C:\Users\21337\Apps\wix311`，来源是官方 `wix311-binaries.zip`，经 `gh-proxy.com` 镜像下载。在能直连 GitHub 的机器上直接 `./gradlew createDistributable` 即可。

另外 `packageVersion` 必须是 `1.0.9` 这种三段式；`description` 使用纯 ASCII，中文会让 jpackage 的 argfile 解析报 `Input length = 1`。

---

## 5. 测试

```bash
./gradlew test
```

`InteropTest` 覆盖：

1. `TransferClient` → `TransferServer` 完整收发，文件名含中文
2. 模拟手机裸 socket 发 `offer`，验证 `accept` / `done` 与路径穿越清理
3. `TransferClient` 写出的 offer 字段（type/from/name/size/mime）与手机端期望一致，30 万字节逐字节比对
4. Windows 非法文件名、保留设备名（CON）、超长 UTF-8 文件名
5. `Protocol.readLine` 不吞掉换行后的文件首字节

---

## 6. 目录结构

```text
LanDropDesktop/
├─ src/main/kotlin/com/landrop/desktop/
│  ├─ Main.kt                 # 窗口、文件对话框、单实例锁
│  ├─ App.kt                  # 根组合、页面切换、设置抽屉、Toast
│  ├─ core/
│  │  ├─ Protocol.kt          # 与手机版一致的线协议
│  │  ├─ Discovery.kt         # UDP 发现 + 单播回应 + 修剪
│  │  ├─ TransferServer.kt    # TCP 接收，.part 落盘后改名
│  │  ├─ TransferClient.kt    # TCP 发送，3 路并发
│  │  ├─ NetworkUtils.kt      # Windows 网卡筛选、子网广播
│  │  ├─ Files.kt             # 文件名清理、去重、MIME
│  │  ├─ HistoryStore.kt      # JSON 历史
│  │  └─ DesktopCore.kt       # 状态机、设置、接收目录
│  └─ ui/
│     ├─ HomeScreen.kt        # 三按钮、虚线暂存框、设备区、发送栏
│     ├─ FileDrop.kt          # 拖放接收（虚线框高亮 + 窗口任意位置）
│     ├─ HistoryScreen.kt
│     ├─ ReceivedFilesScreen.kt
│     ├─ SettingsPanel.kt
│     ├─ Components.kt        # 设备卡、传输卡、历史卡
│     ├─ FileIcons.kt
│     ├─ Formatters.kt
│     └─ theme/Theme.kt       # 双主题与颜色过渡
├─ src/test/kotlin/.../InteropTest.kt
├─ icons/landrop.ico          # exe 图标
└─ screenshots/
```

运行数据（设置、历史、单实例锁）在 `%APPDATA%\LanDrop\`；接收的文件默认在 `%USERPROFILE%\Downloads\LanDrop\`，可在设置中更改保存位置。

---

## 7. 启动自愈

- 启动时清扫接收目录里的 `.*.part` 残留（上次被强停留下的半截文件）
- 设置和历史改为原子写入（先写 `.tmp` 再替换），强停不会写坏
- 传输失败/中断仍会即时提示，接收端会看到「传输失败：连接中断」

## 8. 连接稳定性

这一版针对联调中出现的「抖动、改名断联」做了这些改动：

- 发现超时从 8 秒放宽到 **15 秒**，短暂丢几包不会立刻从设备列表消失
- 除广播外，每 2 秒还向本网段第一个地址 `x.x.x.1` 发一次**单播发现包**，手机热点等过滤客户端广播的 AP 也能互相发现
- 改名后**立即广播并补发 TCP hello**；设备身份始终是 UUID，改名不会重建连接，也不会中断正在传的文件
- 设备列表保持发现顺序，改名不会让卡片跳位置；已选设备短暂离线时保留选择，回来自动恢复，发送栏显示「接收设备已离线」
- 传输 socket 开启 **TCP keepalive**，连接超时放宽到 10 秒

如果仍然不稳，按顺序排查：

1. **Windows 防火墙**：首次运行点「允许」，或用根目录的管理员脚本只放行专用网络
2. **Wi-Fi 网卡省电**：设备管理器 → 网络适配器 → 属性 → 电源管理，取消「允许计算机关闭此设备以节约电源」
3. **AP 隔离**：公司/校园 Wi-Fi 常开启客户端隔离，改用手机热点或家用路由器
4. **手机端**：给 LanDrop 关闭电池优化，保持通知栏「局域网快传」服务运行
5. 信号弱或 2.4G 拥挤时，让两台设备靠近路由器或改用 5G

---

## 9. 已知限制

- **无加密、无认证**：同一局域网内任何运行 LAN Drop 的人都能向你发文件，只在可信网络使用
- **仅 IPv4**：依赖 UDP 广播；企业网络、AP 隔离、部分热点会阻断设备间广播（已用单播回应和 TCP hello 兜底，但 AP 本身隔离客户端时无解）
- **Windows 防火墙**必须放行入站，否则只能发、不能收
- **155 MB**：内含精简 JRE；若要更小，需要改成 GraalVM native-image 或 Python/Electron 方案
- 不支持目录接收、断点续传、压缩；0 字节文件会被拒绝
- 暂存列表在内存里，关闭程序后清空（历史与已接收文件不受影响）
- 关闭窗口即退出，没有最小化到托盘/开机自启
- 手机端对桌面端的识别沿用「设备名 + model」字段，没有专门的电脑图标逻辑；桌面端会按 model 里的「Windows/电脑」显示笔记本图标

---

## 10. 截图

| 深色 | 浅色 |
|---|---|
| ![深色](screenshots/home-dark.png) | ![浅色](screenshots/home-light.png) |
| ![深色设置](screenshots/settings-dark.png) | ![浅色设置](screenshots/settings-light.png) |

![发现对端（模拟手机）](screenshots/peer-discovered-light.png)

![接收文件](screenshots/received-list-light.png)