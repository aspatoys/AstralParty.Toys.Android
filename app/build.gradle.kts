import java.util.zip.ZipFile
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.hiynet.aspatoys"
    compileSdk {
        version = release(37)
    }

    // 版本号由 CI 传入（tag 发布时取 tag 名），本地构建用默认值。
    val appVersionName = (project.findProperty("appVersionName") as String?)?.takeIf { it.isNotBlank() } ?: "2.4.0-beta2"
    val appVersionCode = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 20400

    defaultConfig {
        applicationId = "com.hiynet.aspatoys"
        manifestPlaceholders["appLabel"] = "@string/app_name"
        minSdk = 28
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    packaging {
        jniLibs {
            // 需解压到只读 nativeLibraryDir，以便在 targetSdk 37 (W^X) 下直接执行 libaspatoysrt.so。
            useLegacyPackaging = true
            // NativeAOT 阶段已通过 llvm-objcopy 剥离符号，避免 AGP 重复 strip 告警。
            keepDebugSymbols += "**/libaspatoysrt.so"
        }
    }

    // 正式包签名：本地/CI 用环境变量注入，不把 keystore 或密码写进仓库。
    val releaseKeyStore = System.getenv("ASPATOYS_KEYSTORE")
    signingConfigs {
        if (!releaseKeyStore.isNullOrBlank()) {
            create("release") {
                storeFile = file(releaseKeyStore)
                storePassword = System.getenv("ASPATOYS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ASPATOYS_KEY_ALIAS") ?: "aspatoys"
                keyPassword = System.getenv("ASPATOYS_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (providers.gradleProperty("fontTestBuild").isPresent) {
                applicationIdSuffix = ".fonttest"
                manifestPlaceholders["appLabel"] = "Astral Party Toys 字体测试"
            }
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            optimization {
                enable = true
                // 不对 kotlin.** 做局部重打包，避免 AGP 9.5.1 R8 把 kotlin.text 等多文件门面子类移到默认包而父类仍为包私有引发 IllegalAccessError。
                packageScope = setOf("androidx.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

// ---------------------------------------------------------------- 载荷同步
//
// SDK、托管引导、发行版内置模组、注入后的游戏程序集都是**构建产物**，不进版本库。
// 这个任务把它们从各自来源拷进 src/main/assets/cesium，替代以前的手工复制：
//
//   SDK          -PcesiumSdkDll=<dll>        （默认取工作区里的 loader 工程输出）
//   托管引导      -PcesiumBootstrapDll=<dll>  （默认取 loader/managed 的输出）
//   注入后的程序集 -PcesiumInjectedDll=<dll>   （默认取 outputs/phone 下的产物）
//   发行版模组    -PcesiumReleaseZip=<zip>    （可选；给了就把里面的内置模组同步过来）
val workspaceRoot = rootProject.projectDir.parentFile
val repoRootDir = rootProject.projectDir
val assetsCesium = layout.projectDirectory.dir("src/main/assets/cesium").asFile

fun resolveFile(property: String, env: String, fallback: File): File {
    val fromProperty = (project.findProperty(property) as String?)?.takeIf { it.isNotBlank() }
    val fromEnv = System.getenv(env)?.takeIf { it.isNotBlank() }
    return File(fromProperty ?: fromEnv ?: fallback.path)
}

val cesiumSdk = resolveFile("cesiumSdkDll", "CESIUM_SDK_DLL", File(workspaceRoot, "modding/msvc/loader/CesiumLoader.SDK/bin/Release/netstandard2.0/CesiumLoader.SDK.dll"))
val cesiumBootstrap = resolveFile("cesiumBootstrapDll", "CESIUM_BOOTSTRAP_DLL", File(rootProject.projectDir, "loader/managed/CesiumLoader.Mobile.Bootstrap/bin/Release/netstandard2.0/CesiumLoader.Mobile.Bootstrap.dll"))
val cesiumInjected = resolveFile("cesiumInjectedDll", "CESIUM_INJECTED_DLL", File(workspaceRoot, "outputs/phone/AstralParty.Runtime.injected.dll"))
val cesiumReleaseZip = resolveFile("cesiumReleaseZip", "CESIUM_RELEASE_ZIP", File(""))

val syncLoaderAssets = tasks.register("syncLoaderAssets") {
    // 直接读写 assets 目录、不参与增量跟踪，所以显式退出配置缓存而不是让它报错。
    notCompatibleWithConfigurationCache("同步 assets 载荷：直接文件 IO，不做增量跟踪")
    group = "cesium"
    description = "把 SDK / 引导 DLL / 发行版内置模组 / 注入产物同步到 assets/cesium"

    doLast {
        fun copyOrExplain(source: File, target: File, what: String) {
            if (!source.isFile) {
                if (!target.isFile) {
                    error(
                        "缺少 $what：$source\n" +
                            "先构建它（或给它对应的 -P<property> / 环境变量），" +
                            "或者保留 assets 里已有的产物。"
                    )
                }
                logger.warn("跳过 $what（源文件不存在：$source），沿用 assets 里已有的")
                return
            }
            target.parentFile.mkdirs()
            source.copyTo(target, overwrite = true)
            logger.lifecycle("$what -> ${target.relativeTo(repoRootDir)}  ${source.length()} B")
        }

        copyOrExplain(cesiumSdk, File(assetsCesium, "sdk/CesiumLoader.SDK.dll"), "sdk")
        copyOrExplain(cesiumBootstrap, File(assetsCesium, "bootstrap/CesiumLoader.Mobile.Bootstrap.dll"), "bootstrap")
        copyOrExplain(cesiumInjected, File(assetsCesium, "AstralParty.Runtime.injected.dll"), "injected")

        if (cesiumReleaseZip.isFile) {
            // 整目录重建比增量拷贝可靠：发行版删掉的模组不会残留在 assets 里。
            val modsDir = File(assetsCesium, "mods")
            modsDir.deleteRecursively()
            ZipFile(cesiumReleaseZip).use { zip ->
                var files = 0
                for (entry in zip.entries()) {
                    val name = entry.name
                    if (entry.isDirectory) continue
                    if (!name.startsWith("AstralParty_ModLoader/mods/")) continue
                    if (name.endsWith(".pdb", ignoreCase = true)) continue

                    val relative = name.removePrefix("AstralParty_ModLoader/mods/")
                    require(relative.split('/').none { it == ".." || it == "." || it.isEmpty() } && '\\' !in relative &&
                        ':' !in relative) { "内置模组路径无效：$name" }
                    // cesiumoverlaymod / speedhackmod / freecameramod / fontmod / languageunlockmod 由 mods/build.py 随包覆盖构建（含 Android 日/国服适配版 LanguageUnlockMod 1.1.0）
                    if (relative.substringBefore('/').lowercase() in
                        setOf("cesiumoverlaymod", "speedhackmod", "freecameramod", "fontmod", "languageunlockmod")) continue
                    val target = File(modsDir, relative)
                    target.parentFile.mkdirs()
                    val input = zip.getInputStream(entry)
                    try {
                        target.outputStream().use { output -> input.copyTo(output) }
                    } finally {
                        input.close()
                    }
                    files++
                }
                val mods = modsDir.listFiles()?.count { it.isDirectory } ?: 0
                logger.lifecycle("内置模组 -> assets/cesium/mods  $mods 个模组 / $files 个文件")

                // 发行版清单里的版本号：App 写 installed.json 时用它，避免为了一个版本号再手改代码。
                val manifestEntry = zip.getEntry("cesium-loader.json")
                if (manifestEntry != null) {
                    val text = zip.getInputStream(manifestEntry).use { it.readBytes().toString(Charsets.UTF_8) }
                    val version = Regex("\"version\"\\s*:\\s*\"([^\"]+)\"")
                        .find(text)?.groupValues?.get(1)
                    if (!version.isNullOrBlank()) {
                        File(assetsCesium, "loader.json").writeText(
                            "{\"version\":\"$version\",\"source\":\"${cesiumReleaseZip.name}\"}\n",
                            Charsets.UTF_8,
                        )
                        logger.lifecycle("加载器版本 -> assets/cesium/loader.json  $version")
                    } else {
                        logger.warn("发行版清单里没有 version 字段，沿用 assets 里已有的 loader.json")
                    }
                } else {
                    logger.warn("发行版 zip 里没有 cesium-loader.json，沿用 assets 里已有的 loader.json")
                }
            }
        } else {
            logger.warn("没有指定发行版 zip（-PcesiumReleaseZip），跳过内置模组同步")
        }

        // 构建发行版模组之后再合入安卓悬浮窗，避免发行版同步重建 mods 时将它删除。
        val overlayAssets = File(repoRootDir, "build/builtin-overlay/assets")
        if (overlayAssets.isDirectory) {
            overlayAssets.copyRecursively(assetsCesium, overwrite = true)
        }
        // 清理 v1.5.0 改名前残留的旧接口文件名，防止误打包进 APK。
        File(assetsCesium, "CesiumAndroidApi.dll").takeIf { it.exists() }?.delete()
        val buildModsHint = "先运行 python mods/build.py --refs <游戏引用程序集目录>（详见 mods/README.md）"
        require(File(assetsCesium, "CesiumLoader.Mobile.API.dll").isFile &&
            File(assetsCesium, "mods/CesiumOverlayMod/CesiumOverlayMod.dll").isFile &&
            File(assetsCesium, "mods/SpeedHackMod/SpeedHackMod.dll").isFile &&
            File(assetsCesium, "mods/SpeedHackMod/SpeedHackMod.json").takeIf { it.isFile }
                ?.readText()?.contains("2.5.5-android-panel") == true &&
            File(assetsCesium, "mods/FreeCameraMod/FreeCameraMod.dll").isFile &&
            File(assetsCesium, "mods/FreeCameraMod/FreeCameraMod.json").takeIf { it.isFile }
                ?.readText()?.contains("2.7.2-android-pinch") == true) {
            "缺少内置悬浮窗：$buildModsHint"
        }
        val entry = File(repoRootDir, "mods/CesiumOverlayMod/ModEntry.cs").readText()
        val overlayVersion = Regex("const string OverlayVersion = \"([0-9.]+)\"")
            .find(entry)?.groupValues?.get(1) ?: error("无法读取悬浮窗版本")
        val overlayManifest = File(assetsCesium, "mods/CesiumOverlayMod/CesiumOverlayMod.json")
        val declaredVersion = Regex("\"version\"\\s*:\\s*\"([^\"]+)\"")
            .find(overlayManifest.takeIf { it.isFile }?.readText().orEmpty())?.groupValues?.get(1)
        require(declaredVersion == overlayVersion) {
            "内置悬浮窗清单版本为 $declaredVersion，应为 $overlayVersion：$buildModsHint"
        }
        val overlayBytes = File(assetsCesium, "mods/CesiumOverlayMod/CesiumOverlayMod.dll").readBytes()
        // User strings in the CLI metadata heap can start at odd byte offsets.
        val binary = String(overlayBytes, Charsets.ISO_8859_1)
        require("InvalidDataException\u0000" !in binary && "StringInfo\u0000" !in binary) {
            "内置悬浮窗引用了游戏已裁剪的类型，请重新构建修复版：$buildModsHint"
        }
        fun hasLiteral(value: String) = binary.contains(String(value.toByteArray(Charsets.UTF_16LE), Charsets.ISO_8859_1))
        require(hasLiteral(overlayVersion) && hasLiteral("toys-overlay.txt") && hasLiteral("toys-keys.txt") &&
            binary.contains("PollOptions") && binary.contains("ModConfigLive")) {
            "内置悬浮窗 DLL 缺少 $overlayVersion 版本或设置读取逻辑：$buildModsHint"
        }
        val recovery = File(assetsCesium, "recovery/original.bundle")
        require(recovery.isFile) { "缺少离线恢复原包：先运行 python installer/prepare-recovery.py --bundle <原版__data>" }
        val recoveryHash = MessageDigest.getInstance("SHA-256").digest(recovery.readBytes())
            .joinToString("") { "%02x".format(it) }
        require(recoveryHash == "77da946bf7d331351a93ff16707aab426f534b7577a771f21267478b7bc70c87") {
            "离线恢复原包指纹不符，拒绝打包"
        }
        val runtimeBinary = layout.projectDirectory.file("src/main/jniLibs/arm64-v8a/libaspatoysrt.so").asFile
        require(runtimeBinary.isFile && runtimeBinary.length() >= 64) {
            "缺少本地原生运行时：运行 python runtime/build-runtime.py --out app/src/main/jniLibs"
        }
        val elfBytes = runtimeBinary.readBytes()
        fun u16(off: Int) = (elfBytes[off].toInt() and 0xff) or ((elfBytes[off + 1].toInt() and 0xff) shl 8)
        fun u32(off: Int) = (elfBytes[off].toInt() and 0xff) or ((elfBytes[off + 1].toInt() and 0xff) shl 8) or
            ((elfBytes[off + 2].toInt() and 0xff) shl 16) or ((elfBytes[off + 3].toInt() and 0xff) shl 24)
        fun u64(off: Int) = (u32(off).toLong() and 0xffffffffL) or ((u32(off + 4).toLong() and 0xffffffffL) shl 32)
        require(
            elfBytes[0] == 0x7f.toByte() &&
                elfBytes[1] == 'E'.code.toByte() &&
                elfBytes[2] == 'L'.code.toByte() &&
                elfBytes[3] == 'F'.code.toByte() &&
                elfBytes[4] == 2.toByte() &&
                elfBytes[5] == 1.toByte() &&
                u16(18) == 183
        ) {
            "libaspatoysrt.so 不是有效的 64 位 ARM64 ELF 二进制"
        }
        val phoff = u64(32).toInt()
        val phentsize = u16(54)
        val phnum = u16(56)
        var loadSegments = 0
        for (i in 0 until phnum) {
            val base = phoff + i * phentsize
            if (u32(base) == 1) { // PT_LOAD
                loadSegments++
                require(u64(base + 48) >= 0x4000L) {
                    "libaspatoysrt.so 的 PT_LOAD 段未满足 16 KB 页对齐要求"
                }
            }
        }
        require(loadSegments > 0) { "libaspatoysrt.so 缺少 PT_LOAD 段" }
        val channel = File(assetsCesium, "channel")
        require(File(channel, "references.json").isFile && channel.listFiles()?.count { it.extension == "dll" } == 4) {
            "缺少渠道基准，请先运行 installer/prepare-channel-references.py"
        }
    }
}

tasks.named("preBuild") { dependsOn(syncLoaderAssets) }

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(project(":cesiumcore"))
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
