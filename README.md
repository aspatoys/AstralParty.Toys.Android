<div align="center">

# AstralParty.Toys.Android

## 感谢您选择 AstralParty.Toys.Android！

### 反馈问题与建议：企鹅群 **1078464597** ｜ [Discord](https://discord.gg/SZaYSwGX94)

<img width="128" height="128" alt="UT_AccountHeadShot_70902" src="https://github.com/user-attachments/assets/5033cec1-86a9-41ef-8bda-af56f36a3a0e" />

MOD 管理 · 卡牌方案 · 游戏变速 · 与 Windows 版无缝协作

[![Release](https://img.shields.io/github/v/release/higashitaniyume/AstralParty.Toys.Android?include_prereleases&style=flat-square&label=release)](https://github.com/higashitaniyume/AstralParty.Toys.Android/releases)
[![Release CI](https://img.shields.io/github/actions/workflow/status/higashitaniyume/AstralParty.Toys.Android/build-apk.yml?style=flat-square&label=Release%20CI)](https://github.com/higashitaniyume/AstralParty.Toys.Android/actions/workflows/build-apk.yml)
[![Platform](https://img.shields.io/badge/platform-Android%209+-3DDC84?style=flat-square)](#安装)
[![License](https://img.shields.io/badge/license-AGPL--3.0-555?style=flat-square)](LICENSE)

![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-4285F4?style=flat-square)

[下载最新版](https://github.com/higashitaniyume/AstralParty.Toys.Android/releases/latest) · [发布说明](docs/release-notes/) · [Windows 版本](https://github.com/higashitaniyume/AstralParty.Toys) · [CesiumLoader](https://github.com/higashitaniyume/CesiumLoader)

</div>

---

适配 Android 的 MOD 管理工具，与 [Windows 版本](https://github.com/higashitaniyume/AstralParty.Toys) 配套使用。在手机上浏览与安装社区 MOD、编辑配置、管理卡牌方案，并与 Windows 版本无缝同步。

## 安装

从 [Releases](https://github.com/higashitaniyume/AstralParty.Toys.Android/releases/latest) 下载最新 APK。

**系统要求**：
- 最低可安装系统：Android 9（API 28）或更新版本
- 设备已获取 ROOT 权限，**或** 已安装 [Shizuku](https://shizuku.rikka.app/) 并授予权限
- 已安装 Astral Party 游戏 v3.3.0+（包名：`com.feimo.astralparty`）
- **系统 WebView**：加载器安装和 Windows 资源 MOD 转换依赖系统当前实际选中的 WebView 实现。已知 WebView 版本 83 无法运行现有模块，执行时可能表现为 120 秒超时。请在系统「开发者选项 → WebView 实现」中查看当前选中的组件，并将该组件更新至设备允许的最新版本。

> **存储授权**：如需直接读写共享存储中的模组目录，在「设置 → 目录与存储」授权。Android 9、10 依赖存储读写权限，Android 11 及以上使用「所有文件访问权限」。

## 功能

| 模块 | 能力 |
| --- | --- |
| MOD 市场 | 浏览社区 MOD 目录：搜索、标签筛选、排序与分页；点开 MOD 查看详情、版本历史与 README；下载后校验 SHA-256 完整性；新版本发布时收通知 |
| 已装 MOD | 查看游戏中已加载的 MOD 列表、启用/禁用、编辑配置、删除或回滚；版本依赖检查 |
| MOD 配置 | 编辑每个 MOD 的 `config.json` 内容；多语言字段描述（简体中文、繁體中文、English、日本語）；支持导入/导出配置文件 |
| 卡牌方案 | 导入从 Windows 版本导出的卡牌方案文件；编辑与管理多套自定义卡面方案；一键应用到游戏 |
| 资源 MOD | 在「自定义 → 资源 MOD」导入安卓或 Windows UnityFS 资源 MOD，首次启用时自动转换受支持的 Windows 资源。APK 内置包与热更新缓存共用同一套 Addressables 目录重定向 |
| 音效 / 战损立绘 / 角色 | 音效方案逐条替换与静音；按血量切换的战损立绘；角色官方皮肤互换与自定义皮肤包。方案 ZIP 与 Windows 版互通 |
| 加载器管理 | 一键安装或更新 CesiumLoader；查看加载器版本与运行状态；变速率调整与热键设置 |
| 出厂重置 | 清除所有 MOD 配置与加载器设置，恢复游戏原始状态（谨慎使用） |

内置 CesiumLoader 模组支持 23 个功能：自由相机、回合倒计时、战斗胜率助手、音频替换、自动感谢、快捷短语、帧率解锁、多语言支持等。详见 [加载器文档](https://github.com/higashitaniyume/CesiumLoader#内置模组)。

变速范围为 **1–10 倍**，建议不超过 3 倍；倍率会影响动画与网络超时。

## 与 Windows 版本的协作

本项目是 [AstralParty.Toys](https://github.com/higashitaniyume/AstralParty.Toys) 的 Android 官方端口，两个版本功能对比如下（✅ 支持　⚠️ 部分支持　❌ 不支持　— 不适用）：

| 功能模块 | Windows | Android |
| --- | --- | --- |
| **MOD 管理** | | |
| 浏览 MOD 市场 | ✅ | ✅ |
| 安装与管理 MOD | ✅ | ✅ |
| 编辑 MOD 配置 | ✅ | ✅ |
| MOD 方案保存/切换 | ✅ | ✅ |
| 操作历史与回滚 | ✅ | ❌ |
| 资源模组 | ✅ | 安卓整包替换，支持 Prism 的 `replaceBundle` |
| **游戏自定义** | | |
| 设计卡牌方案 | ✅ | ✅ |
| 导出方案文件 | ✅ | ✅ |
| 导入方案文件 | ✅ | ✅ |
| 动态卡面 | ✅ 视频 / GIF 制作 | ⚠️ 仅应用 Win 版制作的 |
| 主页背景替换 | ✅ | ✅ |
| 游戏字体替换 | ✅ | ✅ 手机字体 / 主题字体 / 导入字库¹ |
| 角色皮肤编辑 | ✅ | ✅ 官方皮肤互换 / 自定义图片、动画、文案² |
| 战损立绘 | ✅ | ✅ 需市场「战损立绘」模组 |
| 音效替换 | ✅ | ✅ 手机上转换音频格式，原版音频不可试听 |
| **游戏管理** | | |
| 回放库管理 | ✅ | ❌ |
| 对局复盘分析 | ✅ | ❌ |
| 游戏多开/档案管理 | ✅ | ❌ |
| 游戏启动（Steam / 绕过 Steam） | ✅ | — |
| 游戏变速 | ✅ 1–100 倍，键盘热键 | ✅ 1–10 倍，游戏内悬浮窗 |
| 游戏内悬浮窗（模组开关、Win 模组按键映射） | — | ✅ |
| 加载器管理 | ✅ | ✅ |
| **社区与联动** | | |
| 组队大厅 | ✅ | ❌ |
| 游戏维基 | ✅ | ❌ |
| 连接手机管理模组与卡面方案 | ✅ | — |
| **系统** | | |
| 界面多语言 | ✅ | ❌ |
| 市场与模组说明多语言 | ✅ | ✅ |
| 深色模式 | ✅ | ✅ |
| 自定义界面背景 | ✅ | ✅ |
| 应用内更新 | ✅ | ✅ |
| 响应式 UI | ✅ | ✅ |

¹ Android 需先在市场安装「系统字体（仅安卓）」（`AndroidFontMod`），未安装时游戏保持默认字体。

² Windows 版从游戏资源包导出原版立绘作为模板的功能，Android 暂不支持；角色方案与皮肤包 ZIP 两端互通。

### 导入资源 MOD

先在目标游戏内完成资源下载，然后打开工具箱「自定义 → 资源 MOD」。可导入单个以原包文件名命名的 `<32 位哈希>.bundle`，也可把多个这样的文件放入同一个 ZIP。缓存样本的目标哈希取自 `AssetBundles/<缓存名>/<目标哈希>/__data` 的第二层。安卓替换包按原包哈希直接使用。Windows 包首次启用时，工具箱在本机按逻辑包名、资源名和当前安卓目录查找原包，再转换贴图、精灵和动画引用。

太刀魔女兵器联动包和 104_03 忍者女仆包可直接导入原始 ZIP。太刀包的两个动画图集使用专门的跨平台包名映射。独立技能资源按同名对象匹配，验证 Windows 和安卓的序列化字段、托管引用类型及对象引用后转换。遇到无法唯一定位的目标、未知纹理格式或不兼容的技能资源时，工具箱会在启用前报错。

希望给 MOD 和文件命名时，可在 ZIP 内放置以下 `prism-pack.json`，其中 `file` 相对于清单所在目录，`targetBundle` 是游戏资源目录中原包的文件名。

```json
{
  "schemaVersion": 1,
  "name": "名片头像",
  "operations": [
    {
      "kind": "replaceBundle",
      "file": "avatar.bundle",
      "targetBundle": "de0cd26ca424166bf962410ad603b880.bundle"
    }
  ]
}
```

导入后手动启用。启用与禁用会关闭目标游戏，再次启动时生效。同一目标包同时只允许一个 MOD 接管。游戏更新后请刷新，以新版本目录和包哈希为准。

**推荐工作流**：
1. 在 Windows 版本上进行回放分析、设计卡牌方案与角色皮肤
2. 导出卡牌方案配置文件
3. 将方案文件通过网盘、Airdrop、蓝牙或数据线传到手机
4. 在 Android 版本上导入并应用到游戏

市场默认连接 `https://forge.hiynet.com`，可在设置中更改为其它部署地址。

## 数据与配置

| 内容 | 存储位置 |
| --- | --- |
| 应用数据与缓存 | `/data/data/com.hiynet.astrapartytoysandroid/` |
| 下载的 MOD 与方案文件 | 应用私有存储或外部存储（取决于权限） |
| 加载器与 MOD 日志 | 游戏数据目录下的 `AstralParty_ModLoader/logs/` |

应用数据包括 MOD 配置、方案文件、下载缓存与操作日志。卸载时可选择保留应用数据；清除应用数据会删除所有配置与缓存。

## 开发

技术栈：**Kotlin · Jetpack Compose · OkHttp · Protobuf**。

在本仓库根目录执行，需要 JDK 21+ 与 Android SDK（compileSdk 37+）：

```bash
# 构建 Debug APK
./gradlew assembleDebug

# 构建 Release APK
./gradlew assembleRelease

# 运行单元测试
./gradlew test

# 运行集成测试（需要连接设备或模拟器）
./gradlew connectedAndroidTest
```

**目录结构**：
- `app/` - 主应用模块（UI 和业务逻辑）
- `cesiumcore/` - CesiumLoader 核心库
- `loader/` - 加载器实现与模组框架
- `mods/` - 内置模组源代码
- `installer/` - APK 构建工具
- `tools/` - 开发工具与脚本

更多文档见 [docs/](docs/) 目录，包括 [卡牌定制](docs/card-customization.md)、[快捷键映射](docs/win-key-mapping.md)、[发布说明](docs/release-notes/) 等。

## 故障排除

**问题**：应用无法访问 MOD 文件系统
- **解决**：确保设备已 ROOT 或安装 Shizuku，并授予应用权限

**问题**：导入卡牌方案后不生效
- **解决**：需要重启游戏；确保 CesiumLoader 已安装且版本正确

**问题**：MOD 下载失败或显示 SHA-256 校验错误
- **解决**：检查网络连接；尝试切换市场地址（设置 → 市场）；清除应用缓存后重试

**问题**：安装加载器或转换 Windows 资源 MOD 时卡住，或表现为 120 秒超时
- **解决**：这两项功能依赖系统当前实际选中的 WebView 实现，WebView 版本 83 无法运行现有模块。请进入系统「开发者选项 → WebView 实现」检查当前生效的 WebView 组件，并将其更新至设备允许的最新版本后重试

运行日志保存在应用数据目录，遇到问题时可导出日志反馈。

## 交流与许可

企鹅：**1078464597** ／ Discord：<https://discord.gg/SZaYSwGX94>。反馈问题时可在应用「关于」界面复制环境信息。

原创代码以 [GNU AGPL-3.0](LICENSE) 发布。Copyright © 2026 Yume Higashitani。

内嵌的 Astral Party 协议程序集与游戏素材归原权利人所有，不属于本项目的授权范围。CesiumLoader 各组件遵循其自身许可，详见 [加载器许可说明](https://github.com/higashitaniyume/CesiumLoader#许可)。
