using System;
using System.Buffers.Binary;
using System.IO;
using System.Text.Json;
using CesiumLoader.SDK.Configuration;
using Xunit;

namespace FontMod.Tests;

public sealed class AndroidFontTests
{
    [Theory]
    [InlineData("a.ttc#2", 0, "a.ttc", 2)]
    [InlineData("a.ttf", 0, "a.ttf", 0)]
    [InlineData("a.ttc", 3, "a.ttc", 3)]
    [InlineData(@"C:\Fonts\Custom.ttc#4", 0, @"C:\Fonts\Custom.ttc", 4)]
    [InlineData("\"/fonts/my font.ttc\"#0", 2, "/fonts/my font.ttc", 0)]
    public void PathSpecParsesPathAndFace(string value, int defaultFace, string path, int face)
    {
        Assert.True(FontPathSpec.TryParse(value, defaultFace, out string actualPath, out int actualFace));
        Assert.Equal(path, actualPath);
        Assert.Equal(face, actualFace);
    }

    [Theory]
    [InlineData("a.ttc#x")]
    [InlineData("a.ttc#-1")]
    [InlineData("a.ttc#2147483648")]
    [InlineData("#2")]
    public void PathSpecRejectsMalformedFace(string value) =>
        Assert.False(FontPathSpec.TryParse(value, 0, out _, out _));

    // CJK family entries from AOSP android-13.0.0_r1 and android-14.0.0_r1 data/fonts/fonts.xml.
    private const string Aosp13 = """
        <familyset>
            <family lang="zh-Hans">
                <font weight="400" style="normal" index="2" postScriptName="NotoSansCJKjp-Regular">
                    NotoSansCJK-Regular.ttc
                </font>
            </family>
        </familyset>
        """;
    private const string Aosp14 = """
        <familyset>
            <family lang="zh-Hans">
                <font weight="400" style="normal" index="2" postScriptName="NotoSansCJKjp-Regular">
                    NotoSansCJK-Regular.ttc
                </font>
            </family>
            <family lang="zh-Hant,zh-Bopo">
                <font weight="400" style="normal" index="3" postScriptName="NotoSansCJKjp-Regular">
                    NotoSansCJK-Regular.ttc
                </font>
            </family>
            <family lang="ja">
                <font weight="400" style="normal" index="0" postScriptName="NotoSansCJKjp-Regular">
                    NotoSansCJK-Regular.ttc
                </font>
            </family>
        </familyset>
        """;

    [Theory]
    [InlineData(Aosp13)]
    [InlineData(Aosp14)]
    public void AospSelectsSimplifiedChineseFaceTwo(string xml)
    {
        string[] result = AndroidFontsXml.Parse(xml, "/system/fonts");
        Assert.Equal("/system/fonts/NotoSansCJK-Regular.ttc#2", result[0]);
    }

    [Fact]
    public void AospFallbackOrderPreservesEachFace() =>
        Assert.Equal(new[]
        {
            "/system/fonts/NotoSansCJK-Regular.ttc#2",
            "/system/fonts/NotoSansCJK-Regular.ttc#3",
            "/system/fonts/NotoSansCJK-Regular.ttc#0",
        }, AndroidFontsXml.Parse(Aosp14, "/system/fonts"));

    [Fact]
    public void CustomizationHandlesLocalesAxesAndRegularWeight()
    {
        const string xml = """
            <fonts-modification>
                <!-- <family lang="ja"><font weight="400">Comment.ttf</font></family> -->
                <family lang="zh-Hant" />
                <family lang="ja">
                    <font weight="700">Bold.otf</font>
                    <font weight="400" style="italic">Italic.otf</font>
                    <font weight="400" index="x">Invalid.ttc</font>
                    <font weight="400">Japanese.otf</font>
                </family>
                <family lang="en, zh-Hans-CN">
                    <font weight='400' style='normal' index='5'>
                        Collection.ttc
                        <axis tag="wght" stylevalue="400"/>
                    </font>
                    <font weight="400" fallbackFor="serif">Serif.otf</font>
                </family>
            </fonts-modification>
            """;
        Assert.Equal(new[] { "/product/fonts/Collection.ttc#5", "/product/fonts/Japanese.otf#0" },
            AndroidFontsXml.Parse(xml, "/product/fonts"));
    }

    [Fact]
    public void SettingsDefaultToThemeAndKeepLegacyWindowsConfigCompatible()
    {
        FontSettings defaults = FontSettings.Read(null);
        Assert.True(defaults.ShouldFollowTheme);
        Assert.True(defaults.SystemFallback);
        Assert.Equal("", defaults.FallbackFonts);
        Assert.Equal(0, defaults.FontFaceIndex);
        Assert.Equal(10, defaults.ThemeCheckIntervalSeconds);
        Assert.Equal(FontSettings.DefaultProbePaths, defaults.ThemeFontProbePaths);

        string directory = Path.Combine(Path.GetTempPath(), "FontModAndroid_" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(directory);
        try
        {
            File.WriteAllText(Path.Combine(directory, "config.json"), JsonSerializer.Serialize(new
            {
                fallbackFonts = FontSettings.WindowsDefaultFallbackFonts,
                followSystemFont = false,
                fontFaceIndex = 4,
                systemFallback = false,
                themeCheckIntervalSeconds = 900,
            }));
            ModConfig config = ModConfig.ForModId(Path.GetFileName(directory), directory);
            FontSettings settings = FontSettings.Read(config);
            Assert.Equal("", settings.FallbackFonts);
            Assert.False(settings.ShouldFollowTheme);
            Assert.False(settings.SystemFallback);
            Assert.Equal(4, settings.FontFaceIndex);
            Assert.Equal(300, settings.ThemeCheckIntervalSeconds);
        }
        finally { Directory.Delete(directory, true); }
    }

    [Fact]
    public void ReloadEventExposesNewRevisionAndTargetSettings()
    {
        string directory = Path.Combine(Path.GetTempPath(), "FontModReload_" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(directory);
        string file = Path.Combine(directory, "config.json");
        try
        {
            File.WriteAllText(file, "{\"followSystemFont\":true}");
            ModConfig config = ModConfig.ForModId(Path.GetFileName(directory), directory);
            long revision = config.Revision;
            long notified = -1;
            config.Changed += changed => notified = changed.Revision;

            File.WriteAllText(file, "{\"followSystemFont\":false}");
            Assert.True(config.ReloadIfChanged());
            Assert.True(notified > revision);
            Assert.Equal(config.Revision, notified);
            Assert.False(FontSettings.Read(config).ShouldFollowTheme);
        }
        finally { Directory.Delete(directory, true); }
    }

    [Fact]
    public void TargetRequiresResolutionAndHonorsManualAndDisabledSettings()
    {
        FontSettings settings = FontSettings.Read(null);
        Assert.False(settings.HasTarget);
        settings.EffectivePath = "/data/font.ttf";
        Assert.True(settings.HasTarget);
        settings.FollowSystemFont = false;
        Assert.False(settings.HasTarget);
        settings.FontFamily = "Roboto";
        Assert.True(settings.HasTarget);
        settings.Enabled = false;
        Assert.False(settings.HasTarget);
    }

    [Fact]
    public void AssetComparisonIncludesIdentityFaceAndResolvedFallbacks()
    {
        FontSettings a = FontSettings.Read(null);
        FontSettings b = FontSettings.Read(null);
        a.EffectivePath = b.EffectivePath = "/data/font.ttc";
        a.ThemeIdentity = b.ThemeIdentity = "a";
        Assert.True(a.SameAssetConfig(b));

        b.ThemeIdentity = "b";
        Assert.False(a.SameAssetConfig(b));
        b.ThemeIdentity = a.ThemeIdentity;

        b.EffectiveFaceIndex = 2;
        Assert.False(a.SameAssetConfig(b));
        b.EffectiveFaceIndex = a.EffectiveFaceIndex;

        b.EffectiveFallbackFonts = "/system/fonts/Example.ttc#2";
        Assert.False(a.SameAssetConfig(b));
    }

    [Fact]
    public void PathFactoryUsesFaceAndDynamicOsMode()
    {
        var factory = AndroidTmpFont.FindPathFactory(typeof(FakeAsset), typeof(TestRenderMode), typeof(TestPopulation));
        Assert.NotNull(factory);
        object result = AndroidTmpFont.CreateFromPath(factory,
            new ResolvedFontFile { FilePath = "/fonts/collection.ttc", FaceIndex = 2 },
            48, 5, 4096, typeof(TestRenderMode), 4165, typeof(TestPopulation), null);
        var asset = Assert.IsType<FakeAsset>(result);
        Assert.Equal("/fonts/collection.ttc#2/48/5/4165/4096/4096/DynamicOS/False", asset.Arguments);
        Assert.Null(AndroidTmpFont.FindPathFactory(typeof(string), typeof(TestRenderMode), typeof(TestPopulation)));
    }

    private enum TestRenderMode { Sdf = 4165 }
    private enum TestPopulation { Static, Dynamic, DynamicOS }

    private sealed class FakeAsset
    {
        internal string Arguments;
        private static FakeAsset CreateFontAsset(string file, int face, int point, int pad, TestRenderMode render,
            int width, int height, TestPopulation mode, bool multi) =>
            new FakeAsset { Arguments = $"{file}#{face}/{point}/{pad}/{(int)render}/{width}/{height}/{mode}/{multi}" };
    }

    [Fact]
    public void TtcExtractsSecondFaceAndRecomputesDirectoryChecksums()
    {
        byte[] ttc = Collection();
        Assert.True(TtcFace.TryExtract(ttc, 1, out byte[] face, out string extension));
        Assert.Equal(".ttf", extension);
        Assert.Equal(0x00010000u, U32(face, 0));
        Assert.Equal(0x68656164u, U32(face, 12));
        Assert.Equal(44u, U32(face, 20));
        Assert.Equal(0x6E616D65u, U32(face, 28));
        Assert.Equal(56u, U32(face, 36));
        Assert.Equal(0x09080700u, U32(face, 32));
        Assert.Equal(0x09080700u, U32(face, 56));
        Assert.Equal(0xb1b0afbau, Sum(face, 0, face.Length));
        Put(face, 52, 0);
        Assert.Equal(U32(face, 16), Sum(face, 44, 12));
    }

    [Fact]
    public void TtcRejectsOutOfRangeAndCorruptTables()
    {
        byte[] ttc = Collection();
        Assert.False(TtcFace.TryExtract(ttc, 2, out _, out _));
        Put(ttc, 100, 0xffffffff);
        Assert.False(TtcFace.TryExtract(ttc, 1, out _, out _));
    }

    private static byte[] Collection()
    {
        var ttc = new byte[128];
        Put(ttc, 0, 0x74746366);
        Put(ttc, 4, 0x00010000);
        Put(ttc, 8, 2);
        Put(ttc, 12, 20);
        Put(ttc, 16, 64);
        for (int face = 0; face < 2; face++)
        {
            int offset = 20 + face * 44;
            Put(ttc, offset, 0x00010000);
            BinaryPrimitives.WriteUInt16BigEndian(ttc.AsSpan(offset + 4), 2);
            Put(ttc, offset + 12, 0x68656164);
            Put(ttc, offset + 20, 108);
            Put(ttc, offset + 24, 12);
            Put(ttc, offset + 28, 0x6e616d65);
            Put(ttc, offset + 36, (uint)(120 + face * 4));
            Put(ttc, offset + 40, 3);
        }
        Put(ttc, 108, 0x00010000);
        Put(ttc, 116, 0xffffffff);
        Put(ttc, 120, 0x010203ff);
        Put(ttc, 124, 0x090807ff);
        return ttc;
    }

    private static uint U32(byte[] bytes, int offset) => BinaryPrimitives.ReadUInt32BigEndian(bytes.AsSpan(offset));
    private static void Put(byte[] bytes, int offset, uint value) =>
        BinaryPrimitives.WriteUInt32BigEndian(bytes.AsSpan(offset), value);

    private static uint Sum(byte[] bytes, int offset, int len)
    {
        uint sum = 0;
        for (int i = 0; i < len; i += 4) sum = unchecked(sum + U32(bytes, offset + i));
        return sum;
    }
}
