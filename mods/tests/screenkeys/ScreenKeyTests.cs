using System;
using System.Collections.Generic;
using System.IO;
using CesiumOverlayMod;
using CesiumLoader.SDK.Inputs;
using FairyGUI;
using UnityEngine;

internal static class ScreenKeyTests
{
    private static int passed;
    private static void Check(bool ok, string name)
    {
        if (!ok) throw new Exception(name);
        passed++;
    }

    private static void Codec()
    {
        Check(ScreenKeyOptions.Parse("")?.Keys.Count == 0, "zero-byte settings open an empty page");
        Check(ScreenKeyOptions.Parse("\ufeffversion=1\nvisible=0")?.Visible == false, "BOM on version line");
        Check(ScreenKeyOptions.Parse("damaged") == null, "nonempty broken header stays protected");
        Check(ScreenKeyOptions.Parse(null) == null, "failed read is distinct from empty");
        var options = new ScreenKeyOptions { Visible = false, Opacity = .5f };
        options.Keys.Add(new ScreenKey { Id = "one", Chord = "Alt+X", Note = "集火|🎯", X = .123f, Y = .75f });
        options.Keys.Add(new ScreenKey { Mod = "Mod", Id = "toggleKey", Enabled = false, Chord = "H" });
        string raw = options.Encode();
        Check(raw.StartsWith("version=1\n") && !raw.Contains("集火"), "header and encoding");
        var back = ScreenKeyOptions.Parse(raw);
        Check(back.Encode() == raw && !back.Visible && back.Opacity == .5f, "round trip");
        Check(back.Keys[0].Note == "集火|🎯" && back.Keys[0].X == .123f, "unicode and position");
        Check(back.Keys[1].Chord == "" && !back.Keys[1].Enabled, "do not freeze mod key");
        string row = raw.Split('\n')[3];
        string broken = "version=1\r\nopacity=-1\nkey=bad\nkey=|!!!|WA==||1|0|0\nkey=|/w==|WA==||1|0|0\n" +
            "key=|Mg==|WA==||1|NaN|0\n" + row.Replace("0.123|0.75", "-9|10") + "\n" + row;
        var parsed = ScreenKeyOptions.Parse(broken);
        Check(parsed.Keys.Count == 1, "malformed lines and duplicate");
        Check(parsed.Opacity == .3f && parsed.Keys[0].X == 0 && parsed.Keys[0].Y == 1, "clamp");
        Check(ScreenKeyOptions.Parse("version=1\nopacity=20").Opacity == 1, "opacity ceiling");
        Check(ScreenKeyOptions.Parse("version=2") == null, "unknown version");
        Check(ScreenKeyOptions.Parse("version=1\n" + new string('a', 65536)) == null, "size limit");
        for (int i = 0; i < 35; i++)
        {
            var extra = new ScreenKeyOptions();
            extra.Keys.Add(new ScreenKey { Id = i.ToString(), Chord = "X" });
            raw += extra.Encode().Split('\n')[3] + "\n";
        }
        Check(ScreenKeyOptions.Parse(raw).Keys.Count == 24, "count limit");
        Check(ScreenKey.Caption("1234567🎯9") == "1234567🎯", "no split surrogate");
        Check(ScreenKey.Caption("1234567e\u0301x") == "1234567e\u0301", "combining accent");
        Check(ScreenKey.Caption("1234567👩🏽‍🚀X") == "1234567👩🏽‍🚀", "joined emoji");
        Check(ScreenKey.Caption("1234567🇨🇳X") == "1234567🇨🇳", "paired regional indicators");
        Check(ScreenKey.Caption("一键集火快捷键") == "一键集火快捷键", "short note");
        Check(ScreenKey.Short("LeftAlt+H") == "Alt+H", "modifier");
        Check(ScreenKey.Short("Alpha1+Keypad1") == "1+N1", "digits");
        Check(ScreenKey.Short("BackQuote+Space+Escape") == "\u0060+空格+Esc", "special keys");
        Check(ScreenKey.Short("F3+X") == "F3+X", "simple keys");
    }

    private static void FileRecovery()
    {
        string dir = Path.Combine(Path.GetTempPath(), "screenkeys-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(dir);
        string path = Path.Combine(dir, "toys-keys.txt");
        try
        {
            Check(ScreenKeyFile.Load(path).Keys.Count == 0 && !File.Exists(path), "missing file remains absent");
            File.WriteAllBytes(path, new byte[0]);
            var settings = ScreenKeyFile.Load(path);
            Check(settings.Keys.Count == 0 && new FileInfo(path).Length == 0, "empty file not rewritten on read");
            settings.Keys.Add(new ScreenKey { Id = "focusKey", Mod = "Mod", Note = "集火", Enabled = false });
            ScreenKeyFile.Save(path, settings);
            Check(ScreenKeyFile.Load(path).Encode() == settings.Encode(), "first save over empty file");
            settings.Keys[0].Enabled = true;
            ScreenKeyFile.Save(path, settings);
            File.WriteAllBytes(path, new byte[0]);
            Check(ScreenKeyFile.Load(path).Encode() == settings.Encode(), "empty file uses latest backup");
            File.Delete(path);
            Check(ScreenKeyFile.Load(path).Keys[0].Enabled, "interrupted move loads backup");
            File.WriteAllText(path, "version=2");
            Check(ScreenKeyFile.Load(path) == null && File.ReadAllText(path) == "version=2", "unknown version beats backup");
            File.WriteAllText(path, new string('x', ScreenKeyOptions.MaxBytes + 1));
            Check(ScreenKeyFile.Load(path) == null, "oversize is not empty");
        }
        finally { Directory.Delete(dir, true); }
    }

    private static void Gestures()
    {
        var a = new ScreenKeyGesture();
        var b = new ScreenKeyGesture();
        Check(a.Begin(0, 0, 0, 0, 8) && !a.Begin(1, 0, 0, 0, 8), "owner");
        Check(a.Tick(.299f) == KeyAction.None && a.Move(0, 7, 0) == KeyAction.None, "slop");
        Check(a.End(0) == KeyAction.Tap && a.End(0) == KeyAction.None, "single tap");
        a.Begin(4, 10, 30, 0, 8);
        b.Begin(5, 10, 30, 0, 8);
        Check(a.End(5) == KeyAction.None && b.Move(4, 200, 200) == KeyAction.None, "ignore other finger");
        Check(a.HitCaptured(4, 900, 500, 900, 500), "camera sees UI even before the button catches up");
        Check(!a.HitCaptured(5, 900, 500, 900, 500), "other finger is not captured");
        Check(!a.HitCaptured(4, 900, 500, 902, 500), "unrelated map position stays touchable");
        Check(a.Move(4, 10, 38) == KeyAction.Drag && a.Tick(1) == KeyAction.None, "drag threshold");
        Check(b.Tick(.3f) == KeyAction.Hold && b.Tick(1) == KeyAction.None, "hold once");
        Check(a.Move(4, 10, 30) == KeyAction.Drag && a.End(4) == KeyAction.Save, "drag stays drag");
        Check(!a.HitCaptured(4, 900, 500, 900, 500), "release restores camera hit testing");
        Check(b.HitCaptured(5, 123, 444, 123.1f, 444), "hold remains on UI after sliding off");
        Check(b.Move(5, 300, 300) == KeyAction.None && b.End(5) == KeyAction.Release, "hold until up");
        a.Begin(0, 0, 0, 0, 8);
        Check(a.Cancel() == KeyAction.Release && a.End(0) == KeyAction.None, "cancel before tap");

        Check(!a.HitCaptured(0, 1, 2, 1, 2), "cancel restores camera hit testing");
        GRoot.inst = new GRoot();
        VirtualKeyboard.Install();
        var kb = VirtualKeyboard.Instance;
        a.Begin(0, 0, 0, 0, 8);
        Check(VirtualKeyboard.PressScreen("a", "Ctrl+X", a.Tick(1) == KeyAction.Hold) == null, "hold accepted");
        VirtualKeyboard.PressScreen("b", "Ctrl+H", false);
        Time.frameCount++;
        Check(kb.GetKey(KeyCode.X) && kb.GetKey(KeyCode.H), "simultaneous");
        if (a.Cancel() == KeyAction.Release) kb.Release("a");
        Time.frameCount++;
        Check(!kb.GetKey(KeyCode.X) && kb.GetKey(KeyCode.LeftControl), "hidden hold releases only its source");
        if (b.Cancel() == KeyAction.Release) kb.Release("b");
        Time.frameCount++;
        Check(!kb.GetKey(KeyCode.H) && !kb.GetKey(KeyCode.LeftControl), "hidden pulse canceled");
        VirtualKeyboard.PressScreen("a", "X", false);
        Time.frameCount++;
        Check(kb.GetKeyDown(KeyCode.X), "first tap");
        VirtualKeyboard.PressScreen("a", "X", false);
        Time.frameCount++;
        Check(kb.GetKeyUp(KeyCode.X) && !kb.GetKey(KeyCode.X), "a quick second tap lets go first");
        Time.frameCount++;
        Check(kb.GetKeyDown(KeyCode.X), "a quick second tap is a new press");
        VirtualKeyboard.PressScreen("a", "X", true);
        Time.frameCount += 60;
        Check(kb.GetKey(KeyCode.X), "hold replaces pulse without toggling");
        kb.Release("a");
        Time.frameCount += 2;
        kb.Aim(new Vector2(300, 400));
        Vector2 at;
        Check(!kb.TryGetMousePosition(out at) || at.x != 300, "the pointer is untouched while no screen key is down");
        VirtualKeyboard.PressScreen(ScreenKey.Prefix + "x", "X", false);
        Time.frameCount++;
        Check(kb.GetKeyDown(KeyCode.X) && kb.TryGetMousePosition(out at) && at.x == 300 && at.y == 400,
            "a screen key points at the last touched spot");
        Time.frameCount += 60;
        kb.GetKey(KeyCode.X);
        Check(!kb.TryGetMousePosition(out at) || at.x != 300, "and lets go of it afterwards");
        VirtualKeyboard.PressScreen("a", "X", true);
        Time.frameCount += 2;
        GRoot.inst.focus = new GTextInput();
        Check(VirtualKeyboard.PressScreen("a", "X", true) != null && !kb.GetKey(KeyCode.X), "text capture");
        GRoot.inst.focus = null;
        InputService.SetBackend(null);
        Check(VirtualKeyboard.PressScreen("b", "H", false) != null, "replaced backend");
        VirtualKeyboard.Uninstall();
    }

    private static void Layout()
    {
        foreach (bool right in new[] { true, false })
        {
            var layout = new KeyLayout(1920, 1080, 1.5f);
            var used = new List<KeyBounds> { new KeyBounds(right ? 0 : 1820, 980, 100, 100) };
            for (int i = 0; i < 24; i++)
            {
                var key = new ScreenKey { Note = i % 2 == 0 ? "八个字的备注示例" : "" };
                Check(layout.Place(key, used, right), "space for all keys");
                var box = layout.Bounds(key.X, key.Y, key.Note);
                Check(!used.Exists(b => b.Overlaps(box)), "avoid avatar and other buttons");
                used.Add(box);
                var portrait = new KeyLayout(480, 800, .8f).Bounds(key.X, key.Y, key.Note);
                Check(portrait.Left >= 0 && portrait.Top >= 0 && portrait.Left + portrait.Width <= 480 &&
                    portrait.Top + portrait.Height <= 800, "rotation");
            }
            var first = new ScreenKey { Note = "集火" };
            layout.Place(first, new List<KeyBounds>(), right);
            Check(right ? first.X > .9f : first.X < .1f, "first button sits on the requested side");
            Check(first.Y > .5f && first.Y < .75f, "first button is clear of the corners");
            var edge = layout.Bounds(-1, 2, "集火");
            Check(edge.Left == 0 && edge.Top + edge.Height == 1080, "caption stays on screen");
        }
    }

    public static void Main()
    {
        Codec();
        FileRecovery();
        Gestures();
        Layout();
        Console.WriteLine($"{passed} pass, 0 fail");
    }
}
