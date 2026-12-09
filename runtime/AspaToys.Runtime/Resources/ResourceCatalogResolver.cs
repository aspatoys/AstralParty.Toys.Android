using System.Text;
using AddressablesTools;
using AddressablesTools.Catalog;
using AddressablesTools.Classes;

namespace AspaToys.Runtime.Resources;

internal readonly record struct ResourceResolveResult(string Hash, string Bundle, string Location);

internal static class ResourceCatalogResolver
{
    // Desktop and mobile use separate animation atlases for this hero.
    // BundleName is the logical Addressables name, stable across content hash changes.
    private static readonly Dictionary<string, string> MobileAtlasMap = new(StringComparer.Ordinal)
    {
        ["21baafe6c8533d714b06be8f7496df63"] = "ecf611749affeeb4069e4c9d743f0abe",
        ["fa1731a65509790402cfd0497229e497"] = "6d8b499b9a2ed2645529239af5083861",
    };

    public static ResourceResolveResult Resolve(byte[] input, byte[] catalog)
    {
        using var src = new BundleSession(input);
        if (src.Assets.file.Metadata.TargetPlatform is not (5 or 19))
            throw new InvalidDataException("目标哈希不在当前目录，且输入不是 Windows 资源包");

        var data = AddressablesCatalogFileParser.FromJsonString(
            Encoding.UTF8.GetString(catalog).TrimStart('\ufeff'));

        var logical = MobileAtlasMap.GetValueOrDefault(src.LogicalName, src.LogicalName);
        var keys = src.Names.Keys
            .Where(k => k.TypeId is 28 or 114)
            .Select(k => k.Name)
            .Distinct();
        var named = keys
            .Where(data.Resources.ContainsKey)
            .SelectMany(k => data.Resources[k])
            .Where(r => r.DependencyKey != null && data.Resources.ContainsKey(r.DependencyKey))
            .SelectMany(r => data.Resources[r.DependencyKey])
            .ToHashSet();

        var all = data.Resources.Values
            .SelectMany(x => x)
            .Where(r => r.ProviderId.EndsWith(".AssetBundleProvider", StringComparison.Ordinal) &&
                        r.Data is WrappedSerializedObject { Object: AssetBundleRequestOptions })
            .DistinctBy(r => r.InternalId)
            .ToArray();

        static string BundleName(ResourceLocation r) =>
            ((AssetBundleRequestOptions)((WrappedSerializedObject)r.Data).Object).BundleName;

        var found = all.Where(r => BundleName(r) == logical).ToArray();
        if (found.Length == 0)
        {
            found = all
                .Where(r => named.Any(n => n.InternalId == r.InternalId) &&
                            !BundleName(r).Contains("monoscripts", StringComparison.Ordinal))
                .ToArray();
        }

        if (found.Length != 1)
            throw new InvalidDataException($"安卓目录中找到 {found.Length} 个候选包：{src.LogicalName}");

        var loc = found[0];
        string hash = Path.GetFileNameWithoutExtension(loc.InternalId.Replace('\\', '/'));
        string location = loc.InternalId.Contains("RuntimePath", StringComparison.Ordinal) ? "apk" : "cache";
        return new ResourceResolveResult(hash, BundleName(loc), location);
    }
}
