using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Text;
using CesiumAndroid;
using CesiumLoader.SDK.Configuration;
using CesiumLoader.SDK.Mods;
using CesiumOverlayMod;

namespace LiveConfigTests
{
    internal sealed class TestMod : ModBase
    {
        public int OnConfigChangedCalls;
        public int ChangedEventCalls;
        public override string Name => "TestMod";
        public override string Version => "1.0.0";
        public override void OnConfigChanged() { OnConfigChangedCalls++; }
    }

    internal static class Program
    {
        private static int passed;
        private static int failed;

        private static void Check(bool cond, string label)
        {
            if (cond) { passed++; Console.WriteLine("  ok   " + label); }
            else { failed++; Console.Error.WriteLine("  FAIL " + label); }
        }

        private static int Main()
        {
            string sandbox = Path.Combine(Path.GetTempPath(), "cesium-liveconfig-tests-" + Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(sandbox);
            try
            {
                Environment.SetEnvironmentVariable("CESIUM_LOADER_DIR", sandbox);
                Environment.SetEnvironmentVariable("CESIUM_MODS_DIR", Path.Combine(sandbox, "mods"));
                Environment.SetEnvironmentVariable("CESIUM_LOG_DIR", Path.Combine(sandbox, "logs"));

                TestPatchJsonScalar();
                TestReadFieldsAndDualHotReload(sandbox);
                TestParseAndStep();
                TestOverlayLogs(sandbox);
                TestOverlayOptionsEdge();
                TestOverlayThemeCaching(sandbox);
                TestLogTruncation(sandbox);
            }
            finally
            {
                try { Directory.Delete(sandbox, true); } catch { }
            }

            Console.WriteLine("\nSUMMARY: " + passed + " passed, " + failed + " failed");
            return failed == 0 ? 0 : 1;
        }

        private static void TestPatchJsonScalar()
        {
            string raw = "{\n"
                + "  \"enabled\": true,\n"
                + "  \"opacity\": 0.5,\n"
                + "  \"pressMode\": \"Hold\",\n"
                + "  \"_comments\": {\n"
                + "    \"enabled\": { \"zh-Hans\": \"总开关\" },\n"
                + "    \"opacity\": { \"zh-Hans\": \"透明度\" }\n"
                + "  }\n"
                + "}\n";

            string p1 = ModConfigLive.PatchJsonScalar(raw, "enabled", "false");
            Check(p1 != null && p1.Contains("\"enabled\": false"), "PatchJsonScalar updates bool");
            Check(p1 != null && p1.Contains("\"zh-Hans\": \"总开关\""), "PatchJsonScalar preserves _comments");

            string p2 = ModConfigLive.PatchJsonScalar(p1, "opacity", "0.75");
            Check(p2 != null && p2.Contains("\"opacity\": 0.75"), "PatchJsonScalar updates decimal");
            Check(p2 != null && p2.Contains("\"opacity\": { \"zh-Hans\": \"透明度\" }"), "PatchJsonScalar does not corrupt duplicate key in _comments");

            string p3 = ModConfigLive.PatchJsonScalar(p2, "pressMode", "\"Toggle\"");
            Check(p3 != null && p3.Contains("\"pressMode\": \"Toggle\""), "PatchJsonScalar updates string");
            Check(ModConfigLive.PatchJsonScalar(p3, "missingKey", "1") == null, "PatchJsonScalar returns null for missing key");
        }

        private static void TestReadFieldsAndDualHotReload(string sandbox)
        {
            string modDir = Path.Combine(sandbox, "mods", "SampleLiveMod");
            Directory.CreateDirectory(modDir);
            string cfgPath = Path.Combine(modDir, "config.json");
            File.WriteAllText(cfgPath,
                "{\n"
                + "  \"count\": 10,\n"
                + "  \"opacity\": 0.5,\n"
                + "  \"pressMode\": \"Hold\",\n"
                + "  \"toggleKey\": \"H\",\n"
                + "  \"label\": \"hello\",\n"
                + "  \"items\": [1, 2, 3],\n"
                + "  \"enabled\": true,\n"
                + "  \"_comments\": {\n"
                + "    \"enabled\": { \"zh-Hans\": \"启用开关\" },\n"
                + "    \"count\": { \"zh-Hans\": \"次数上限\" },\n"
                + "    \"opacity\": { \"en\": \"Transparency\" }\n"
                + "  }\n"
                + "}\n");

            ModConfig.ClearCache();
            var ctx = ModRegistry.Register("SampleLiveMod", "1.0.0", "test", "desc", typeof(TestMod).Assembly);
            var mod = new TestMod();
            typeof(ModContext).GetProperty("Mod").SetValue(ctx, mod);
            typeof(ModContext).GetProperty("State").SetValue(ctx, ModLifecycleState.Initialized);
            ctx.Config.Changed += _ => mod.ChangedEventCalls++;

            Check(ModConfigLive.HasEditableConfig(ctx), "HasEditableConfig true for sample mod");

            var fields = ModConfigLive.ReadFields(ctx);
            Check(fields.Count == 7, "ReadFields excludes _comments (7 fields)");
            Check(fields[0].Key == "enabled" && fields[0].Kind == LiveFieldKind.Boolean, "enabled hoisted to index 0");
            Check(fields[0].Description == "启用开关", "zh-Hans comment resolved");

            var countField = fields.Find(f => f.Key == "count");
            var opacityField = fields.Find(f => f.Key == "opacity");
            var pressField = fields.Find(f => f.Key == "pressMode");
            var keyField = fields.Find(f => f.Key == "toggleKey");
            var textField = fields.Find(f => f.Key == "label");
            var complexField = fields.Find(f => f.Key == "items");

            Check(countField != null && countField.Kind == LiveFieldKind.Integer, "count classified as Integer");
            Check(opacityField != null && opacityField.Kind == LiveFieldKind.Float && opacityField.Description == "Transparency", "opacity classified as Float with en fallback");
            Check(pressField != null && pressField.Kind == LiveFieldKind.Choice && pressField.Choices.Length == 2, "pressMode classified as Choice");
            Check(keyField != null && keyField.Kind == LiveFieldKind.Key, "toggleKey classified as Key");
            Check(textField != null && textField.Kind == LiveFieldKind.Text, "label classified as Text");
            Check(complexField != null && complexField.Kind == LiveFieldKind.Complex, "items classified as Complex");

            // Immediate bool toggle fires BOTH Config.Changed AND ModBase.OnConfigChanged AND persists.
            var save1 = ModConfigLive.ApplyScalar(ctx, "enabled", false, deferDiskSave: false, now: 10f);
            Check(save1 == LiveSaveOutcome.Saved, "immediate save succeeded");
            Check(mod.ChangedEventCalls == 1, "Config.Changed fired (CombatOddsMod / ActivityLogMod pattern)");
            Check(mod.OnConfigChangedCalls == 1, "ModBase.OnConfigChanged fired");
            Check(File.ReadAllText(cfgPath).Contains("\"enabled\": false"), "disk file patched in place");
            Check(File.ReadAllText(cfgPath).Contains("\"启用开关\""), "disk _comments preserved after patch");

            // Debounced numeric step updates memory + notifies immediately, flushes to disk on deadline.
            var save2 = ModConfigLive.ApplyScalar(ctx, "count", 15L, deferDiskSave: true, now: 20f);
            Check(save2 == LiveSaveOutcome.PendingDebounce, "numeric step deferred disk save");
            Check(ctx.Config.GetInt("count") == 15, "memory updated immediately");
            Check(mod.ChangedEventCalls == 2 && mod.OnConfigChangedCalls == 2, "callbacks fired immediately on step");
            Check(File.ReadAllText(cfgPath).Contains("\"count\": 10"), "disk untouched before debounce deadline");

            ModConfigLive.TickPendingSaves(20.3f);
            Check(File.ReadAllText(cfgPath).Contains("\"count\": 10"), "disk still untouched before 0.6s");

            ModConfigLive.TickPendingSaves(20.7f);
            Check(File.ReadAllText(cfgPath).Contains("\"count\": 15"), "disk flushed after debounce deadline");

            // External edit + ReloadFromDisk pulls new value and notifies both listeners.
            File.WriteAllText(cfgPath, File.ReadAllText(cfgPath).Replace("\"count\": 15", "\"count\": 42"));
            bool reloaded = ModConfigLive.ReloadFromDisk(ctx);
            Check(reloaded && ctx.Config.GetInt("count") == 42, "ReloadFromDisk picked up external edit");
            Check(mod.ChangedEventCalls == 3 && mod.OnConfigChangedCalls == 3, "ReloadFromDisk notified both Changed and OnConfigChanged");
        }

        private static void TestParseAndStep()
        {
            var opField = ModConfigLive.BuildField("opacity", 0.5, "透明度", null);
            Check(Math.Abs(Convert.ToDouble(ModConfigLive.StepNumber(opField, +1), CultureInfo.InvariantCulture) - 0.55) < 1e-6, "opacity step +0.05");
            Check(ModConfigLive.TryParseInput(opField, "2.5", out object clamped, out _) && Math.Abs(Convert.ToDouble(clamped) - 1.0) < 1e-6, "opacity input clamped to 1.0");
            Check(!ModConfigLive.TryParseInput(opField, "abc", out _, out _), "invalid float rejected");

            var keyField = ModConfigLive.BuildField("toggleKey", "H", "热键", null);
            Check(ModConfigLive.TryParseInput(keyField, "F3", out object k1, out _) && (string)k1 == "F3", "valid key F3 accepted");
            Check(ModConfigLive.TryParseInput(keyField, "None", out object k2, out _) && (string)k2 == "None", "None key accepted");
            Check(!ModConfigLive.TryParseInput(keyField, "NotAKey!", out _, out _), "invalid key rejected");
        }

        private static void TestOverlayLogs(string sandbox)
        {
            string logsDir = Path.Combine(sandbox, "logs");
            Directory.CreateDirectory(logsDir);
            string errFile = Path.Combine(logsDir, "mod-errors-20261222-010000.log");
            string actFile = Path.Combine(logsDir, "activity-mod-20261222-010000.log");
            string bootFile = Path.Combine(logsDir, "bootstrap-20261222-010000.log");
            File.WriteAllText(errFile, "err line 1\nerr line 2\n");
            File.WriteAllText(actFile, "act line 1\n");
            File.WriteAllText(bootFile, "boot ok\n");
            Environment.SetEnvironmentVariable("CESIUM_ERROR_LOG_FILE", errFile);
            Environment.SetEnvironmentVariable("CESIUM_ACTIVITY_LOG_FILE", actFile);

            var errs = OverlayLogs.ReadTail("errors", 10);
            Check(errs.Count == 2 && errs[1] == "err line 2", "OverlayLogs reads mod-errors tail");
            var boots = OverlayLogs.ReadTail("boot", 10);
            Check(boots.Count == 1 && boots[0] == "boot ok", "OverlayLogs discovers latest bootstrap log");

            var bundle = new StringBuilder();
            OverlayLogs.AppendExportBundle(bundle);
            string text = bundle.ToString();
            Check(text.Contains("err line 2") && text.Contains("act line 1") && text.Contains("boot ok"), "ExportBundle includes all log channels");
        }

        private static void TestOverlayOptionsEdge()
        {
            var opts = new OverlayOptions { Center = 0.45f, Edge = "RIGHT" };
            string wire = opts.Encode();
            Check(wire.Contains("edge=right"), "OverlayOptions encodes normalized edge");
            var parsed = OverlayOptions.Parse(wire);
            Check(parsed.Edge == "right", "OverlayOptions round-trips edge");

            var unset = new OverlayOptions();
            Check(!unset.Encode().Contains("edge="), "unset edge omitted from wire format");
            Check(OverlayOptions.Parse("version=1\nedge=top\n").Edge == string.Empty, "invalid edge normalized to empty");
        }

        private static void TestOverlayThemeCaching(string sandbox)
        {
            string dataDir = Path.Combine(sandbox, "data");
            Directory.CreateDirectory(dataDir);
            string path = Path.Combine(dataDir, "toys-appearance.txt");
            File.WriteAllText(path, "light\nlight\n");
            Check(OverlayTheme.Poll() && !OverlayTheme.Dark, "Theme polls light");
            Check(!OverlayTheme.Poll(), "Theme unchanged returns false via cache");
            File.WriteAllText(path, "system\ndark\n");
            Check(OverlayTheme.Poll() && OverlayTheme.Dark, "Theme system falls back to resolved dark without JNI");
            File.WriteAllText(path, "system\nlight\n");
            Check(OverlayTheme.Poll() && !OverlayTheme.Dark, "Theme system falls back to resolved light without JNI");
        }

        private static void TestLogTruncation(string sandbox)
        {
            string logPath = AndroidApi.LogPath;
            Directory.CreateDirectory(Path.GetDirectoryName(logPath));
            // Seed a >512 KB developer.log so the next trim cycle compacts it.
            var big = new StringBuilder(600 * 1024);
            for (int i = 0; i < 6000; i++)
                big.Append("2026-12-22 00:00:00 line-").Append(i).Append(" xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx\n");
            File.WriteAllText(logPath, big.ToString());
            for (int i = 0; i < 65; i++) AndroidApi.Log("after-trim-" + i);
            string after = File.ReadAllText(logPath);
            Check(after.Length < 400 * 1024 && after.Contains("after-trim-64"), "AndroidApi.Log trims oversized developer.log");
        }
    }
}
