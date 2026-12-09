using System.Text;
using AspaToys.Runtime.AssemblyPatching;
using AspaToys.Runtime.Cli;
using AspaToys.Runtime.Resources;

namespace AspaToys.Runtime;

public static class Program
{
    private const int ProtocolVersion = 1;
    private const int MaxErrorChars = 700;
    private static readonly string[] Capabilities = ["assembly-patch", "resource-convert"];

    public static int Main(string[] args)
    {
        TryConfigureUtf8Console();
        return Run(args);
    }

    internal static int Run(string[] args)
    {
        try
        {
            if (args.Length == 0)
                throw new UsageException("缺少子命令：version | assembly patch | resource resolve | resource convert");

            return args[0] switch
            {
                "version" => RunVersion(args.AsSpan(1)),
                "assembly" => RunAssembly(args.AsSpan(1)),
                "resource" => RunResource(args.AsSpan(1)),
                _ => throw new UsageException($"未知命令：{args[0]}"),
            };
        }
        catch (UsageException error)
        {
            WriteError(error.Message);
            return ExitCodes.Usage;
        }
        catch (UnsupportedRuntimeException error)
        {
            WriteError(error.Message);
            return ExitCodes.UnsupportedRuntime;
        }
        catch (Exception error)
        {
            WriteError(error.Message);
            return ExitCodes.Error;
        }
    }

    private static int RunVersion(ReadOnlySpan<string> args)
    {
        if (args.Length != 0)
            throw new UsageException("version 命令不接受额外参数");

        var response = new VersionResponse(
            Protocol: ProtocolVersion,
            Name: "AspaToys.Runtime",
            Dotnet: Environment.Version.ToString(2),
            Capabilities: Capabilities);
        ProtocolWriter.WriteJson(response, ProtocolJsonContext.Default.VersionResponse);
        return ExitCodes.Ok;
    }

    private static int RunAssembly(ReadOnlySpan<string> args)
    {
        if (args.Length == 0 || args[0] != "patch")
            throw new UsageException("用法：assembly patch --in <in.dll> --out <out.dll> --package <pkg> [--reference]");

        var parsed = CommandArgs.Parse(args[1..], new HashSet<string>(StringComparer.Ordinal) { "--reference" });
        var inputPath = parsed.Require("--in");
        var outputPath = parsed.Require("--out");
        var packageName = parsed.Require("--package");
        var reference = parsed.HasFlag("--reference");

        var inputBytes = File.ReadAllBytes(inputPath);
        var result = RuntimeAssemblyPatcher.Patch(inputBytes, packageName, reference);
        ProtocolWriter.WriteAtomicBytes(outputPath, result.Bytes);

        ProtocolWriter.WriteJson(
            new AssemblyPatchResponse(result.Bytes.Length, result.HasAssetHooks),
            ProtocolJsonContext.Default.AssemblyPatchResponse);
        return ExitCodes.Ok;
    }

    private static int RunResource(ReadOnlySpan<string> args)
    {
        if (args.Length == 0)
            throw new UsageException("用法：resource <resolve|convert> ...");

        return args[0] switch
        {
            "resolve" => RunResourceResolve(args[1..]),
            "convert" => RunResourceConvert(args[1..]),
            _ => throw new UsageException($"未知 resource 子命令：{args[0]}"),
        };
    }

    private static int RunResourceResolve(ReadOnlySpan<string> args)
    {
        var parsed = CommandArgs.Parse(args, new HashSet<string>(StringComparer.Ordinal));
        var inputPath = parsed.Require("--in");
        var catalogPath = parsed.Require("--catalog");

        var resolved = ResourceCatalogResolver.Resolve(
            File.ReadAllBytes(inputPath),
            File.ReadAllBytes(catalogPath));

        ProtocolWriter.WriteJson(
            new ResourceResolveResponse(resolved.Hash, resolved.Bundle, resolved.Location),
            ProtocolJsonContext.Default.ResourceResolveResponse);
        return ExitCodes.Ok;
    }

    private static int RunResourceConvert(ReadOnlySpan<string> args)
    {
        var parsed = CommandArgs.Parse(args, new HashSet<string>(StringComparer.Ordinal));
        var inputPath = parsed.Require("--in");
        var originalPath = parsed.Require("--original");
        var outputPath = parsed.Require("--out");

        var converted = ResourcePackConverter.ConvertPack(
            File.ReadAllBytes(inputPath),
            File.ReadAllBytes(originalPath));
        ProtocolWriter.WriteAtomicBytes(outputPath, converted);

        ProtocolWriter.WriteJson(
            new ResourceConvertResponse(converted.LongLength),
            ProtocolJsonContext.Default.ResourceConvertResponse);
        return ExitCodes.Ok;
    }

    private static void WriteError(string? message)
    {
        var normalized = string.IsNullOrWhiteSpace(message) ? "未知错误" : message.Replace('\r', ' ').Replace('\n', ' ').Trim();
        if (normalized.Length > MaxErrorChars)
            normalized = normalized[..MaxErrorChars];
        Console.Error.WriteLine(normalized);
    }

    private static void TryConfigureUtf8Console()
    {
        try
        {
            Console.OutputEncoding = new UTF8Encoding(encoderShouldEmitUTF8Identifier: false);
        }
        catch
        {
            // Non-interactive redirected descriptors on Android/Linux do not need codepage changes.
        }
    }
}
