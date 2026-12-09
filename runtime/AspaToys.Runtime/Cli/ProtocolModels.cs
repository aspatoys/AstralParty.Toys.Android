using System.Text.Json;
using System.Text.Json.Serialization;

namespace AspaToys.Runtime.Cli;

internal sealed record VersionResponse(
    int Protocol,
    string Name,
    string Dotnet,
    string[] Capabilities);

internal sealed record AssemblyPatchResponse(
    int Bytes,
    bool AssetHooks);

internal sealed record ResourceResolveResponse(
    string Hash,
    string Bundle,
    string Location);

internal sealed record ResourceConvertResponse(
    long Bytes);

[JsonSourceGenerationOptions(PropertyNamingPolicy = JsonKnownNamingPolicy.CamelCase)]
[JsonSerializable(typeof(VersionResponse))]
[JsonSerializable(typeof(AssemblyPatchResponse))]
[JsonSerializable(typeof(ResourceResolveResponse))]
[JsonSerializable(typeof(ResourceConvertResponse))]
internal sealed partial class ProtocolJsonContext : JsonSerializerContext;

internal static class ProtocolWriter
{
    public static void WriteJson<T>(T value, System.Text.Json.Serialization.Metadata.JsonTypeInfo<T> typeInfo)
    {
        Console.Out.WriteLine(JsonSerializer.Serialize(value, typeInfo));
    }

    public static void WriteAtomicBytes(string destinationPath, byte[] data)
    {
        var full = Path.GetFullPath(destinationPath);
        var dir = Path.GetDirectoryName(full);
        if (!string.IsNullOrEmpty(dir))
            Directory.CreateDirectory(dir);

        var tempPath = $"{full}.{Environment.ProcessId}.{Guid.NewGuid():N}.tmp";
        try
        {
            File.WriteAllBytes(tempPath, data);
            File.Move(tempPath, full, overwrite: true);
        }
        catch
        {
            try
            {
                if (File.Exists(tempPath)) File.Delete(tempPath);
            }
            catch
            {
                // Best-effort cleanup of temp file.
            }
            throw;
        }
    }
}
