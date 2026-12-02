# 来源

`CharacterSkinMod` 的源码来自 [CesiumLoader](https://github.com/higashitaniyume/CesiumLoader)：

| 本目录文件 | 上游位置 |
| --- | --- |
| `ModEntry.cs` `ModEntry.Patch.cs` `ActorPlayback.cs` `AnimationPlayback.cs` `SchemeRuntimePlan.cs` `SkinLayoutAliases.cs` `CharacterSkinConfigDocs.cs` `config.json` `README.md` | `mods/CharacterSkinMod/` |
| `CharacterSkinManifest.cs` `CharacterSkinScheme.cs` | `shared/CharacterSkins/` |
| `ProbeReflection.cs` | `mods/CharacterProbeMod/` |

`CardTextureLoader.cs`、`CardFileUri.cs`、`CardAnimation.cs` 使用本仓库 `mods/CardSkinMod/` 的安卓版本
（`file://` URI 与跨帧请求修正），不使用桌面版。

官方发行包不包含此模组。工具箱把它打包在 `assets/cesium/optional/CharacterSkinMod`，
只在「自定义 → 角色」里启用方案或点「安装」时写入游戏，不随加载器自动部署。
