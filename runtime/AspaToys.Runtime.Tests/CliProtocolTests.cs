using System.Text.Json;
using AspaToys.Runtime.Cli;
using AspaToys.Runtime.Resources;
using AssetsTools.NET.Extra;
using Xunit;

namespace AspaToys.Runtime.Tests;

public sealed class CliProtocolTests
{
    [Fact]
    public void VersionCommandEmitsProtocolV1Json()
    {
        var (exit, stdout, stderr) = CaptureRun(["version"]);
        Assert.Equal(ExitCodes.Ok, exit);
        Assert.Equal(string.Empty, stderr);

        using var doc = JsonDocument.Parse(stdout);
        Assert.Equal(1, doc.RootElement.GetProperty("protocol").GetInt32());
        Assert.Equal("AspaToys.Runtime", doc.RootElement.GetProperty("name").GetString());
        Assert.Contains("assembly-patch", doc.RootElement.GetProperty("capabilities").EnumerateArray().Select(e => e.GetString()));
        Assert.Contains("resource-convert", doc.RootElement.GetProperty("capabilities").EnumerateArray().Select(e => e.GetString()));
    }

    [Fact]
    public void MissingCommandReturnsUsageExitCode()
    {
        var (exit, _, stderr) = CaptureRun([]);
        Assert.Equal(ExitCodes.Usage, exit);
        Assert.NotEmpty(stderr);
    }

    [Fact]
    public void CorruptAssemblyReturnsUnsupportedRuntimeExitCode()
    {
        var dir = Path.Combine(Path.GetTempPath(), "aspatoys-rt-test-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(dir);
        try
        {
            var input = Path.Combine(dir, "bad.dll");
            var output = Path.Combine(dir, "out.dll");
            File.WriteAllBytes(input, "invalid-pe"u8.ToArray());

            var (exit, _, stderr) = CaptureRun(["assembly", "patch", "--in", input, "--out", output, "--package", "com.feimo.astralparty"]);
            Assert.Equal(ExitCodes.UnsupportedRuntime, exit);
            Assert.NotEmpty(stderr);
            Assert.False(File.Exists(output));
        }
        finally
        {
            Directory.Delete(dir, recursive: true);
        }
    }

    [Fact]
    public void UnityFsBlockWriterRoundTripsThroughAssetsManager()
    {
        var payload = new byte[200_000];
        for (int i = 0; i < payload.Length; i++) payload[i] = (byte)(i % 251);

        var body = new UnityFsBlockWriter();
        body.Append(payload);
        var bundleBytes = UnityFsBlockWriter.Build([("CAB-test", 4u, body)], "2022.3.62f3");

        var manager = new AssetsManager();
        try
        {
            var inst = manager.LoadBundleFile(new MemoryStream(bundleBytes), "roundtrip.bundle", true);
            var names = inst.file.GetAllFileNames();
            Assert.Single(names);
            Assert.Equal("CAB-test", names[0]);
            inst.file.GetFileRange(0, out long start, out long size);
            Assert.Equal(payload.Length, size);
            inst.file.DataReader.Position = start;
            Assert.Equal(payload, inst.file.DataReader.ReadBytes((int)size));
        }
        finally
        {
            manager.UnloadAll();
        }
    }

    private static (int ExitCode, string Stdout, string Stderr) CaptureRun(string[] args)
    {
        var origOut = Console.Out;
        var origErr = Console.Error;
        using var outWriter = new StringWriter();
        using var errWriter = new StringWriter();
        try
        {
            Console.SetOut(outWriter);
            Console.SetError(errWriter);
            var code = Program.Run(args);
            return (code, outWriter.ToString().Trim(), errWriter.ToString().Trim());
        }
        finally
        {
            Console.SetOut(origOut);
            Console.SetError(origErr);
        }
    }
}
