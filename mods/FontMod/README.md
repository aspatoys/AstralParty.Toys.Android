# 系统字体（跟随手机主题）

适用于已安装 CesiumLoader 的吉星派对安卓版。模组跟随手机主题字体，替换游戏内 FairyGUI、旧版动态字体和场景中的 TMP 文本。也可以手动选择 `.ttf`、`.otf` 或 `.ttc` 字库。

在工具箱打开「模组 → 安装本地模组」，选择 `FontMod-android-1.1.0-android-theme.1.zip`，然后完全重启游戏。已有 FontMod 配置会保留。清空 `fontPath` 和 `fontFamily` 后，`followSystemFont: true` 会启用自动跟随。将 `enabled` 设为 `false` 可以恢复游戏默认字体。

## 配置

配置文件位于加载器的 `mods/FontMod/config.json`。可通过工具箱的模组配置编辑器修改。

| 键 | 默认值 | 作用 |
| --- | --- | --- |
| `enabled` | `true` | 字体替换总开关。 |
| `followSystemFont` | `true` | 清空手动目标后，使用手机主题字体。 |
| `fontPath` | `""` | 手动字库路径，可写成 `/system/fonts/NotoSansCJK-Regular.ttc#2`。相对路径可放在模组或加载器目录中。 |
| `fontFaceIndex` | `0` | 手动路径的 TTC 字面编号。路径末尾的 `#编号` 优先。 |
| `fontFamily` | `""` | 手动系统字体族名。`fontPath` 优先。 |
| `fontStyle` | `""` | 手动字体族的样式或字重提示，例如 `Regular`。 |
| `systemFallback` | `true` | 追加系统简体中文、繁体中文和日文字库，为 SDF 图集补字。 |
| `fallbackFonts` | `""` | 逗号分隔的字体族名或 `路径#编号`。放在系统回退之前。 |
| `themeFontProbePaths` | `/data/system/theme/fonts/,/data/themes/0/fonts/,/data/skin/fonts/,/data/fonts/,/data/system/font/` | 主题字体解析失败时依次尝试的路径，仅使用游戏可读的字库。 |
| `themeCheckIntervalSeconds` | `10` | 每隔多少秒检测主题字体变化。范围为 0–300。`0` 关闭定期检查。 |
| `applyToAllFonts` | `true` | 同时替换标题和数字等装饰字体。 |
| `titleFontPath` | `""` | 为装饰字体指定单独的字库，支持 `#编号`。 |
| `replaceTmpFonts` / `replaceSceneTmpText` | `true` | 替换 FairyGUI 的 TMP 字体和场景 TMP 文本。 |
| `bridgeDynamicToSdf` | `true` | 旧版 DynamicFont 使用同一套动态 SDF 字体。 |
| `checkCoverage` | `true` | 检查旧版动态字体替换路径的缺字情况。 |
| `atlasSize` / `samplingPointSize` / `atlasPadding` | `4096` / `48` / `5` | 调整 SDF 图集大小、采样和边距。可把 `atlasSize` 调为 `2048` 以减少显存使用。 |
| `tmpFontScale` / `normalWeight` / `boldWeight` | `1.0` / `0.0` / `0.15` | 调整 SDF 字号缩放和字重。 |
| `warmupGameCharset` | `true` | 启动后预热游戏常用字形。 |

## 兼容性

Android 12 及以上优先使用游戏进程实际可见的系统字体。部分 ROM 只会在特定应用中启用主题字体。Android 11 及以下使用配置中的可读路径。切换主题后，如果 ROM 没有刷新游戏进程的字体，请完全重启游戏。

加载器的 `data/FontMod-android-status.json` 提供字体来源、实际字库路径、TTC 字面、回退列表和应用状态。`source` 为 `shaper`、`probe`、`manual` 或 `none`，其中 `none` 表示保持游戏默认字体。
