using AddressablesTools;
using AddressablesTools.Classes;
using AddressablesTools.Catalog;
using AssetsTools.NET;
using AssetsTools.NET.Extra;
using AssetRipper.TextureDecoder.Bc;
using System.Runtime.InteropServices.JavaScript;
using System.Runtime.Versioning;
using System.Text;

namespace Cesium.CachePatcher;

public static partial class ResourceConversion
{
    private sealed class Bundle : IDisposable
    {
        internal readonly AssetsManager Manager = new();
        internal readonly BundleFileInstance Container;
        internal readonly AssetsFileInstance Assets;
        internal readonly Dictionary<(int,string), List<AssetFileInfo>> Names = new();
        internal readonly string LogicalName;
        internal Bundle(byte[] input)
        {
            Container = Manager.LoadBundleFile(new MemoryStream(input), "input.bundle", true);
            Assets = Manager.LoadAssetsFileFromBundle(Container, 0);
            foreach (var obj in Assets.file.AssetInfos)
            {
                if (obj.TypeId is not (28 or 213 or 74 or 114 or 142)) continue;
                string name;
                if (obj.TypeId == 142)
                    name = Field(obj)["m_Name"].AsString;
                else
                {
                    var reader = Assets.file.Reader;
                    reader.Position = obj.GetAbsoluteByteOffset(Assets.file);
                    // Player-layout MonoBehaviour: game object, enabled + padding, script.
                    if (obj.TypeId == 114) reader.Position += 28;
                    name = reader.ReadCountStringInt32();
                }
                var key = (obj.TypeId, name);
                if (!Names.TryGetValue(key, out var group)) Names[key] = group = new();
                group.Add(obj);
            }
            LogicalName = Path.GetFileNameWithoutExtension(Names.Keys.Single(k => k.Item1 == 142).Item2);
        }
        internal AssetTypeValueField Field(AssetFileInfo obj) => Manager.GetBaseField(Assets, obj);
        internal byte[] Node(string name, long offset, int length)
        {
            var file = Container.file;
            int idx = file.GetAllFileNames().IndexOf(name);
            if (idx < 0) throw new InvalidDataException("缺少流文件 " + name);
            file.GetFileRange(idx, out long start, out long size);
            if (offset < 0 || length < 0 || offset > size - length) throw new InvalidDataException("纹理流越界");
            file.DataReader.Position = start + offset;
            return file.DataReader.ReadBytes(length);
        }
        public void Dispose() => Manager.UnloadAll();
    }

    // Desktop and mobile use separate animation atlases for this hero. BundleName is
    // the logical Addressables name, stable across content hash changes.
    private static readonly Dictionary<string,string> mobileAtlas = new()
    {
        ["21baafe6c8533d714b06be8f7496df63"] = "ecf611749affeeb4069e4c9d743f0abe",
        ["fa1731a65509790402cfd0497229e497"] = "6d8b499b9a2ed2645529239af5083861"
    };

    [JSExport, SupportedOSPlatform("browser")]
    public static string Resolve(byte[] input, byte[] catalog)
    {
        using var src = new Bundle(input);
        if (src.Assets.file.Metadata.TargetPlatform is not (5 or 19))
            throw new InvalidDataException("目标哈希不在当前目录，且输入不是 Windows 资源包");
        var data = AddressablesCatalogFileParser.FromJsonString(Encoding.UTF8.GetString(catalog).TrimStart('\ufeff'));
        var logical = mobileAtlas.GetValueOrDefault(src.LogicalName, src.LogicalName);
        var keys = src.Names.Keys.Where(k => k.Item1 is 28 or 114).Select(k => k.Item2).Distinct();
        var named = keys.Where(data.Resources.ContainsKey).SelectMany(k => data.Resources[k])
            .Where(r => r.DependencyKey != null && data.Resources.ContainsKey(r.DependencyKey))
            .SelectMany(r => data.Resources[r.DependencyKey]).ToHashSet();
        var all = data.Resources.Values.SelectMany(x => x)
            .Where(r => r.ProviderId.EndsWith(".AssetBundleProvider") && r.Data is WrappedSerializedObject { Object: AssetBundleRequestOptions })
            .DistinctBy(r => r.InternalId).ToArray();
        string Name(AddressablesTools.Catalog.ResourceLocation r) => ((AssetBundleRequestOptions)((WrappedSerializedObject)r.Data).Object).BundleName;
        var found = all.Where(r => Name(r) == logical).ToArray();
        if (found.Length == 0) found = all.Where(r => named.Any(n => n.InternalId == r.InternalId) && !Name(r).Contains("monoscripts")).ToArray();
        if (found.Length != 1) throw new InvalidDataException($"安卓目录中找到 {found.Length} 个候选包：{src.LogicalName}");
        var loc = found[0];
        string hash = Path.GetFileNameWithoutExtension(loc.InternalId.Replace('\\','/'));
        return string.Join("|", hash, Name(loc), loc.InternalId.Contains("RuntimePath") ? "apk" : "cache");
    }

    [JSExport, SupportedOSPlatform("browser")]
    public static byte[] ConvertPack(byte[] input, byte[] original)
    {
        using var src = new Bundle(input);
        using var dst = new Bundle(original);
        if (dst.Assets.file.Metadata.TargetPlatform != 13) throw new InvalidDataException("目标不是安卓原包");
        var files = dst.Container.file.GetAllFileNames();
        string stream = files[0] + ".win.resS";
        var pixels = new BundleBlocks();
        var map = new Dictionary<long,long>();
        var jobs = new List<(AssetFileInfo from,AssetFileInfo to)>();
        bool animated = src.Names.Keys.Any(k => k.Item1 == 74);
        foreach (var (key, objects) in src.Names)
        {
            int type = key.Item1;
            if (type == 142 || (animated && type == 114)) continue;
            if (objects.Count != 1) throw new InvalidDataException("对象名称不唯一：" + key.Item2);
            var from = objects[0];
            AssetFileInfo to;
            if (dst.Names.TryGetValue(key, out var matches) && matches.Count == 1) to = matches[0];
            else if (type == 213)
            {
                long id = from.PathId;
                while (dst.Assets.file.GetAssetInfo(id) != null || map.ContainsValue(id)) id++;
                to = AssetFileInfo.Create(dst.Assets.file, id, type, null);
                dst.Assets.file.Metadata.AddAssetInfo(to);
            }
            else throw new InvalidDataException("缺少安卓对象：" + key.Item2);
            map[from.PathId] = to.PathId;
            jobs.Add((from,to));
        }
        if (jobs.Count == 0) throw new InvalidDataException("包内没有可转换对象");
        foreach (var (from,to) in jobs)
        {
            if (from.TypeId == 114)
            {
                // The standalone skill asset contains a managed-reference registry. Preserve its
                // serialized bytes, only when both platform schemas and script slots agree.
                var s = src.Field(from); var t = dst.Field(to);
                if (s["m_Script"]["m_PathID"].AsLong != t["m_Script"]["m_PathID"].AsLong ||
                    s["m_Script"]["m_FileID"].AsInt != t["m_Script"]["m_FileID"].AsInt ||
                    src.Assets.file.Metadata.Externals.Count != 1 || dst.Assets.file.Metadata.Externals.Count != 1 ||
                    from.TypeId != to.TypeId || keyName(s) != "VSkill_Hero115")
                    throw new InvalidDataException("此脚本资源的安卓结构尚未适配");
                var reader = src.Assets.file.Reader;
                reader.Position = from.GetAbsoluteByteOffset(src.Assets.file);
                to.SetNewData(reader.ReadBytes(checked((int)from.ByteSize)));
            }
            else if (from.TypeId == 28) ConvertTexture(src, dst, from, to, pixels, stream);
            else
            {
                var tree = src.Field(from);
                Remap(tree, map);
                to.SetNewData(tree);
            }
        }
        if (animated) ExtendPreloads(dst, map.Values);
        using var cab = new MemoryStream();
        dst.Assets.file.Write(new AssetsFileWriter(cab));
        var nodes = new List<(string,uint,BundleBlocks)>();
        for (int i = 0; i < files.Count; i++)
        {
            var blocks = new BundleBlocks();
            dst.Container.file.GetFileRange(i, out _, out long size);
            blocks.Append(i == 0 ? cab.ToArray() : dst.Node(files[i], 0, checked((int)size)));
            nodes.Add((files[i],dst.Container.file.BlockAndDirInfo.DirectoryInfos[i].Flags,blocks));
        }
        if (pixels.Length > 0) nodes.Add((stream,0,pixels));
        return BundleBlocks.Build(nodes,dst.Assets.file.Metadata.UnityVersion);
    }
    private static string keyName(AssetTypeValueField field) => field["m_Name"].AsString;
    private static void ExtendPreloads(Bundle dst, IEnumerable<long> objects)
    {
        var info = dst.Assets.file.GetAssetsOfType(AssetClassID.AssetBundle).Single();
        var ab = dst.Field(info);
        var table = ab["m_PreloadTable.Array"].Children;
        var template = table.First().TemplateField;
        var original = table.ToArray();
        foreach (var entry in ab["m_Container.Array"].Children)
        {
            var target = entry["second"];
            var range = original.AsSpan(target["preloadIndex"].AsInt, target["preloadSize"].AsInt).ToArray();
            var present = range.Where(p => p["m_FileID"].AsInt == 0).Select(p => p["m_PathID"].AsLong).ToHashSet();
            var missing = objects.Where(id => !present.Contains(id)).Distinct().ToList();
            if (missing.Count == 0) continue;
            target["preloadIndex"].AsInt = table.Count;
            table.AddRange(range);
            foreach (long id in missing)
            {
                var item = ValueBuilder.DefaultValueFieldFromTemplate(template);
                item["m_PathID"].AsLong = id;
                table.Add(item);
            }
            target["preloadSize"].AsInt = range.Length + missing.Count;
        }
        info.SetNewData(ab);
    }
    private static void Remap(AssetTypeValueField field, Dictionary<long,long> map)
    {
        if (field.TypeName.StartsWith("PPtr<"))
        {
            long id = field["m_PathID"].AsLong;
            if (id == 0) return;
            if (field["m_FileID"].AsInt != 0 || !map.TryGetValue(id, out var target))
                throw new InvalidDataException($"无法映射动画引用 {field.TypeName} {id}");
            field["m_PathID"].AsLong = target;
            return;
        }
        foreach (var child in field.Children) Remap(child, map);
    }
    private static void ConvertTexture(Bundle src, Bundle dst, AssetFileInfo from, AssetFileInfo to, BundleBlocks pixels, string stream)
    {
        var s = src.Field(from); var t = dst.Field(to);
        int w = s["m_Width"].AsInt, h = s["m_Height"].AsInt;
        if (w <= 0 || h <= 0 || (long)w*h > 16777216) throw new InvalidDataException("纹理尺寸超出限制");
        var sd = s["m_StreamData"];
        byte[] raw = sd["size"].AsUInt > 0 ? src.Node(sd["path"].AsString.Split('/').Last(),sd["offset"].AsLong,checked((int)sd["size"].AsUInt)) : s["image data"].AsByteArray;
        byte[] rgba;
        int format = s["m_TextureFormat"].AsInt;
        int blocks = ((w + 3) / 4) * ((h + 3) / 4);
        int required = format switch { 10 => blocks * 8, 12 or 25 => blocks * 16, 4 => w*h*4, _ => 0 };
        if (raw.Length < required) throw new InvalidDataException("纹理流长度不足");
        switch (format)
        {
            case 25: Bc7.Decompress(raw,w,h,out rgba); break;
            case 10: Bc1.Decompress(raw,w,h,out rgba); break;
            case 12: Bc3.Decompress(raw,w,h,out rgba); break;
            case 4: rgba = raw.AsSpan(0,required).ToArray(); break;
            default: throw new InvalidDataException("暂不支持此 Windows 纹理格式：" + s["m_TextureFormat"].AsInt);
        }
        // This decoder version returns BGRA32.
        if (format != 4)
            for (int i=0;i<rgba.Length;i+=4) (rgba[i],rgba[i+2])=(rgba[i+2],rgba[i]);
        t["m_Width"].AsInt=w; t["m_Height"].AsInt=h;
        t["m_TextureFormat"].AsInt=4; t["m_MipCount"].AsInt=1; t["m_CompleteImageSize"].AsUInt=(uint)rgba.Length;
        var dest = t["m_StreamData"];
        dest["path"].AsString=$"archive:/{dst.Container.file.GetAllFileNames()[0]}/{stream}";
        dest["offset"].AsULong=(ulong)pixels.Length;dest["size"].AsUInt=(uint)rgba.Length;
        t["image data"].AsByteArray=Array.Empty<byte>();
        pixels.Append(rgba);to.SetNewData(t);
    }
}
