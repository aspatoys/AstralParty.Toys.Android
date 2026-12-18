# 安全策略 / Security Policy

> **English Note:** If you discover a security vulnerability in **AstralParty.Toys.Android**, please report it privately via [GitHub Private Vulnerability Reporting](https://github.com/aspatoys/AstralParty.Toys.Android/security/advisories/new) rather than opening a public issue.

感谢您关注 **AstralParty.Toys.Android** 的安全性。鉴于移动端工具涉及 Shizuku / Root 权限与游戏资源文件写入，我们高度重视应用的权限边界与数据安全，欢迎通过负责任的方式向我们报告安全漏洞。

---

## 受支持的版本

本项目采用滚动发布模式，仅对**当前最新正式版本**提供安全修复。建议所有用户及时更新至最新正式版 APK。

| 版本 | 是否提供安全更新 |
| --- | --- |
| 最新正式版（当前 `2.x` 最新 Release） | ✅ 支持 |
| 早期 `2.x` / `1.x` 版本 | ❌ 不支持（请升级至最新版） |
| Beta / 预发行版 / 第三方重签名或修改 APK | ❌ 不支持 |

---

## 如何报告安全漏洞

**请勿通过公开渠道披露漏洞细节**，包括但不限于 GitHub Issues、Pull Requests、QQ 群、Discord、Telegram 或任何公开社区。

### 上报渠道

请通过 GitHub 官方私密漏洞上报通道提交报告：

- **GitHub Private Vulnerability Reporting**：<https://github.com/aspatoys/AstralParty.Toys.Android/security/advisories/new>（或在仓库顶部进入 **Security → Advisories → Report a vulnerability**）

### 报告建议包含的信息

为帮助我们尽快定位与复现问题，请在报告中尽量提供：

- 受影响的 **AstralParty.Toys.Android** 版本、Android 系统版本及授权模式（Shizuku / Root）；
- 漏洞类型与受影响模块（如 Shizuku / Root 执行层、文件/ZIP 导入、市场下载与更新、导出组件或隐私存储）；
- 清晰的最小复现步骤、恶意输入样本或概念验证（PoC）；
- 潜在安全影响评估，以及可选的修复建议。

### 响应与披露流程

- **初步确认**：我们通常会在收到报告后 **3–7 天内**进行初步回复并确认受理；
- **评估与修复**：确认问题后，我们会评估严重程度、制定修复方案，并在新版本 APK 中发布补丁；
- **协调披露**：在修复版本发布或与报告者协商一致前，请对漏洞细节保持保密。发布安全公告时，经报告者同意可标注致谢；
- **说明**：本项目为社区维护的开源项目，目前不设漏洞赏金计划（Bug Bounty）。

---

## 安全范围（In-Scope）

以下问题属于本仓库的安全漏洞范围，欢迎优先报告：

- **Shizuku / Root 高权限执行安全**：通过 Shizuku `shell` 或 Root 读写游戏私有目录、搬移模组目录或执行热更 bundle 补丁时存在的 **Shell 命令注入**、参数注入、符号链接跟随或路径穿越导致越权读写目标目录之外的文件；
- **Android 组件暴露与跨应用劫持**：未受适当保护的导出 Activity、Service、BroadcastReceiver、ContentProvider、FileProvider 或 Deep Link 导致的未授权操作与敏感文件泄露；
- **外部包与资源解析安全**：导入社区 MOD ZIP、Content Patcher 内容包、卡面/角色/音效方案或跨平台 UnityFS 资源包时的目录穿越（Zip Slip）、恶意清单触发越权写入或异常解压耗尽内存；
- **下载与自更新完整性**：市场模组下载、加载器在线更新或应用内 APK 更新过程中的 SHA-256 校验绕过、非 HTTPS 传输降级或临时文件可被同机其他应用竞争篡改（TOCTOU）；
- **隐私与日志泄露**：应用日志导出、本地缓存或共享存储中意外泄露账号会话凭据或非必要敏感信息。

---

## 不在安全范围内（Out-of-Scope）

以下情况属于预期机制或项目边界之外，不构成应用自身的安全漏洞：

- **必要的系统权限申请**：请求 Shizuku / Root 授权、存储访问权限（含 Android 11+ 所有文件访问权限）及悬浮窗权限是读写游戏私有数据目录和提供局内控制面板的必要前提，不视为权限滥用漏洞；
- **第三方游戏模组本身的恶意行为**：用户主动导入或安装的第三方模组运行在目标游戏进程中，无安全沙箱隔离；恶意第三方模组请向市场或社区举报下架；
- **已失陷设备的本地提权攻击**：设备上其他恶意应用本身已获得 Root 或 Shizuku 权限后的攻击场景；
- **《Astral Party》游戏本体问题**：目标游戏自身或其官方服务端的问题。

---

## 用户安全使用建议

- **认准官方下载与校验**：仅从 [GitHub Releases](https://github.com/aspatoys/AstralParty.Toys.Android/releases) 或官方 CNB 镜像下载 APK，并可核对 Release 附带的 SHA-256 校验文件；
- **谨慎授予与管理权限**：仅在信任的环境下为本应用授予 Shizuku / Root 权限，避免在已安装来源不明高权限应用的设备上混用；
- **谨慎导入未知来源资源包与模组**：优先使用经过社区审核的市场资源，不随意导入未知来源的 DLL 模组；
- **分享导出日志前注意检查**：公开反馈问题时请检查导出日志是否包含您不愿公开的本地信息，并保持应用更新至最新版本。

---

## 关联仓库安全策略

如果您发现的问题位于 Windows 桌面端或 CesiumLoader 核心/SDK，请前往对应仓库报告：

- **AstralParty.Toys（Windows 桌面端）**：[higashitaniyume/AstralParty.Toys — SECURITY.md](https://github.com/higashitaniyume/AstralParty.Toys/blob/master/SECURITY.md)
- **CesiumLoader（加载器与 SDK）**：[higashitaniyume/CesiumLoader — SECURITY.md](https://github.com/higashitaniyume/CesiumLoader/blob/master/SECURITY.md)
