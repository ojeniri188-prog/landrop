# LAN DROP · 局域网文件快传

开源（MIT）的局域网文件快传项目：Android 手机与 Windows 电脑在同一 Wi-Fi 或热点下自动发现、直接互传文件，不登录、不上云、不压缩。本仓库包含 Android 客户端、Windows 桌面版源码以及下载站。

- 安装链接（下载站）：https://landrop.1253705.xyz/（Cloudflare Pages 自定义域名；备用 GitHub Pages：https://ojeniri188-prog.github.io/landrop/）
- 发布页（安装包下载）：https://github.com/ojeniri188-prog/landrop/releases

> **AI 辅助完成声明**：本项目的全部内容——包括 Android 客户端与 Windows 桌面版的代码、下载站的页面与样式、文案、截图处理与本说明文档——均由 AI 辅助完成：由 AI（Claude）生成和编写，人工提出需求、审核、测试并决定发布。项目按「现状」（AS IS）提供，不附带任何明示或暗示的担保，使用风险自负；详见 [LICENSE](LICENSE)。

## 仓库结构

```text
.
├─ index.html / assets/ / site.webmanifest   # 下载站页面（GitHub Pages 根目录）
├─ downloads/                                # Android APK 安装包
├─ android/                                  # Android 客户端源码（Kotlin + Jetpack Compose）
├─ desktop/                                  # Windows 桌面版源码（Kotlin + Compose Desktop）
├─ LICENSE                                   # MIT 许可证
└─ README.md
```

## 下载站说明

下载站本身是静态单页，纯 HTML / CSS / JavaScript，无后端、无构建步骤、无外部依赖。

### 文件

```text
.
├─ index.html                        # 页面
├─ assets/
│  ├─ styles.css                     # 样式（深色 / 浅色主题、响应式）
│  ├─ main.js                        # 主题切换、滚动动效、复制 SHA、FAQ
│  ├─ app-icon.png                   # 应用图标 512px
│  ├─ app-icon-192.png               # 页头 / favicon
│  ├─ home.webp                      # vivo S7 真机首页截图（1.2.5 浅色）
│  ├─ phone-home-peer.webp           # 真机首页深色（发现 Windows 电脑）
│  ├─ phone-received.webp            # 真机接收文件页
│  ├─ phone-settings.webp            # 真机设置面板
│  ├─ desktop-light.png              # Windows 桌面版浅色截图
│  ├─ desktop-dark.png               # Windows 桌面版深色截图
│  └─ og-image.png                   # 社交分享预览图 1200×630
├─ downloads/
│  ├─ LanDrop-v1.2.1.apk             # 旧版安装包
│  ├─ LanDrop-v1.2.2.apk             # 旧版安装包
│  ├─ LanDrop-v1.2.3.apk             # 上一版安装包
│  ├─ LanDrop-v1.2.5.apk             # 当前 Android 安装包
│  ├─ LanDrop-1.0.9-setup.exe        # Windows 桌面版安装包
│  └─ LanDrop-1.0.9-portable.zip     # Windows 桌面版绿色版
├─ site.webmanifest
├─ serve.bat                         # Windows 本地预览
└─ README.md
```

## Android APK 信息

- 包名：`com.landrop.app`
- 版本：`1.2.5`（versionCode 18）
- 大小：16,711,365 字节（约 16 MB）
- 最低系统：Android 8.0（API 26）
- 签名：Android Debug（测试包，不适合上架商店）
- SHA-256：
  `a9169ad59d68b20f52c7bb8f878b939acf48076fc9effd5a84adaf36bca81883`

## Windows 桌面版信息

来源：工作区 `LanDropDesktop/`（当前 1.0.9），与 Android 版共用同一套局域网协议。

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `downloads/LanDrop-1.0.9-setup.exe` | 96,724,480 字节（约 92 MB） | `91d43dad77d381b7bbe42078cd9865482895f3536bddd4c24365c73a9ffdbbdd` |
| `downloads/LanDrop-1.0.9-portable.zip` | 95,054,894 字节（约 91 MB） | `fbb728930b154caa0981703b76dba6f7d45131d3b8dfdbfc41ca51e1f10f093f` |

- 系统：Windows 10 / 11
- 安装版按用户安装，不需要管理员权限；绿色版解压后保留整个文件夹
- 安装包未做代码签名；首次启动会请求防火墙放行 UDP 45888 / TCP 45889

> Cloudflare Pages 的单文件上限是 25 MiB，上面两个桌面安装包约 92 MB，不能直接随 Pages 部署；需要改放 Cloudflare R2（自定义域名 / 公开桶）或外部下载地址。

## 本地预览

最简单：直接双击 `index.html`。

想在手机上通过局域网访问：

1. 双击 `serve.bat`（需要 Python 3）
2. 电脑浏览器打开 `http://localhost:8080`
3. 手机与电脑连同一 Wi-Fi，访问 `http://<电脑局域网 IP>:8080`

也可以手动执行：

```bash
cd internet
python -m http.server 8080 --bind 0.0.0.0
```

Windows 防火墙首次可能询问，允许 Python 的局域网访问即可。

## 发布到互联网（当前方案：Cloudflare Pages + GitHub 自动部署，GitHub Pages 备用）

- 仓库：`https://github.com/ojeniri188-prog/landrop`（公开）
- 站点地址（安装链接）：`https://landrop.1253705.xyz/`
- 自定义域名：`1253705.xyz` 托管在同账号 Cloudflare DNS 下，子域名 `landrop` 绑定到 Pages 项目（`landrop.1253705.xyz` CNAME → `landrop-site.pages.dev`，Cloudflare 自动签发 HTTPS 证书）
- Pages 默认地址：`https://landrop-site.pages.dev/`
- 备用站点（GitHub Pages）：`https://ojeniri188-prog.github.io/landrop/`
- Cloudflare Pages 项目名 `landrop-site`（`landrop.pages.dev` 已被他人占用），由 GitHub Actions 自动部署：`.github/workflows/deploy-pages.yml` 在 push 到 `main` 时运行，把站点文件复制到 `dist/` 后用 `wrangler pages deploy` 上传
  - 仓库 Secrets：`CLOUDFLARE_API_TOKEN`（权限：账户 → Cloudflare Pages → 编辑；区域 → DNS → 编辑）、`CLOUDFLARE_ACCOUNT_ID`
  - 本地手动部署：`python tools/cf_deploy.py`（见 LanDrop 目录的 `tools/`），或 `npx wrangler pages deploy dist --project-name=landrop-site`
- `_headers`：`.apk` 的 MIME 为 `application/vnd.android.package-archive`，加附件下载头；`/assets/*` 和 `/downloads/*` 缓存 1 天
- 进仓库的文件：`index.html`、`assets/`、`site.webmanifest`、`downloads/LanDrop-v1.2.5.apk`、`_headers`、`README.md`
- 不进仓库的文件（见 `.gitignore`）：旧版 APK 和两个约 92 MB 的 Windows 安装包
- Windows 桌面版安装包放在 GitHub Releases，标签 `v1.2.5`，附件：
  - `LanDrop-1.0.9-setup.exe` → `https://github.com/ojeniri188-prog/landrop/releases/download/v1.2.5/LanDrop-1.0.9-setup.exe`
  - `LanDrop-1.0.9-portable.zip` → `https://github.com/ojeniri188-prog/landrop/releases/download/v1.2.5/LanDrop-1.0.9-portable.zip`
- `index.html` 里这两个按钮的 `href` 已指向上面的 Releases 地址
- Cloudflare Pages 单文件上限 25 MiB：16 MB 的 APK 可直接托管；两个约 92 MB 的桌面安装包不能随 Pages 部署，继续走 Releases（或改放 Cloudflare R2）

Cloudflare Pages 项目已创建（Direct Upload 类型），自定义域 `landrop.1253705.xyz` 已在项目 → 自定义域中绑定，DNS 记录与 HTTPS 证书由 Cloudflare 自动管理。重新创建时：Dashboard → Workers & Pages → Create → Pages → Direct Upload，配好 Actions Secrets 后 push 一次即自动部署。

GitHub Pages 仍保留为备用：源为 `main` 分支根目录，无需构建命令；仓库 Settings → Pages → Build and deployment → Source 选 `Deploy from a branch`，Branch 选 `main` / `(root)`。

也可以换用其他静态托管：

- **Netlify Drop**：把 `internet` 文件夹拖到 https://app.netlify.com/drop，几秒后得到公网地址
- **Cloudflare Pages / Vercel**：新建项目，上传或连接该目录，无需构建命令
- 任意支持静态文件的主机 / 对象存储 + CDN

注意：

- 必须保留 `downloads/` 相对路径，APK 才能下载
- 16 MB 的 APK 在常见静态托管上没问题
- 发布后建议把 `index.html` 里的 `og:image` 改为绝对 URL（例如 `https://你的域名/assets/og-image.png`），社交平台才能正确抓取预览图
- 如果主机把 `.apk` 当作 `text/html`，在主机端补充 MIME：`application/vnd.android.package-archive`（大多数静态托管会按 `application/octet-stream` 下载，配合链接的 `download` 属性即可）

## 更新版本

1. 把新 APK 放进 `downloads/`，文件名保持语义化（如 `LanDrop-v1.2.1.apk`）
2. 改 `index.html` 里的版本号、大小、下载链接和 SHA-256
3. 更新本 README
4. 重新计算校验：

```bash
sha256sum downloads/LanDrop-vX.Y.Z.apk
```

## 设计说明

- 深色默认：墨绿黑背景 + 米白主按钮 + 青绿点缀，与应用「深空雷达」视觉一致
- 浅色主题：暖白背景 + 石墨主按钮
- 主题选择写入 `localStorage`，刷新保持
- 手机模型、雷达扫描、浮动状态卡均为 CSS 绘制，无图片依赖
- 动效尊重 `prefers-reduced-motion`
- 页面不包含统计脚本、第三方字体或追踪代码

## 注意

LAN DROP 的传输没有加密和认证，只适合可信局域网；网站和应用内都已提示。APK 为 debug 签名测试包，请只在可信渠道分享。