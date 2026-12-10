using AssetRipper.TextureDecoder.Bc;
using AssetsTools.NET;
using AssetsTools.NET.Extra;

namespace AspaToys.Runtime.Resources;

internal static class ResourcePackConverter
{
    private const long MaxTexturePixels = 16_777_216; // 4096 x 4096

    public static byte[] ConvertPack(byte[] input, byte[] original)
    {
        using var src = new BundleSession(input);
        using var dst = new BundleSession(original);
        if (dst.Assets.file.Metadata.TargetPlatform != 13)
            throw new InvalidDataException("目标不是安卓原包");

        var files = dst.Container.file.GetAllFileNames();
        string stream = files[0] + ".win.resS";
        var pixels = new UnityFsBlockWriter();
        var map = new Dictionary<long, long>();
        var jobs = new List<(AssetFileInfo From, AssetFileInfo To)>();
        bool animated = src.Names.Keys.Any(k => k.TypeId == 74);

        foreach (var (key, objects) in src.Names)
        {
            int type = key.TypeId;
            if (type == 142 || (animated && type == 114)) continue;
            if (objects.Count != 1)
                throw new InvalidDataException("对象名称不唯一：" + key.Name);

            var from = objects[0];
            AssetFileInfo to;
            if (dst.Names.TryGetValue(key, out var matches) && matches.Count == 1)
            {
                to = matches[0];
            }
            else if (type == 213)
            {
                long id = from.PathId;
                while (dst.Assets.file.GetAssetInfo(id) != null || map.ContainsValue(id)) id++;
                to = AssetFileInfo.Create(dst.Assets.file, id, type, null);
                dst.Assets.file.Metadata.AddAssetInfo(to);
            }
            else
            {
                throw new InvalidDataException("缺少安卓对象：" + key.Name);
            }

            map[from.PathId] = to.PathId;
            jobs.Add((from, to));
        }

        if (jobs.Count == 0)
            throw new InvalidDataException("包内没有可转换对象");

        foreach (var (from, to) in jobs)
        {
            if (from.TypeId == 114)
            {
                SkillAssetConverter.Replace(
                    src.Assets.file, dst.Assets.file,
                    from, to, src.Field(from), dst.Field(to), map);
            }
            else if (from.TypeId == 28)
            {
                ConvertTexture(src, dst, from, to, pixels, stream);
            }
            else
            {
                var tree = src.Field(from);
                RemapPointers(tree, map);
                to.SetNewData(tree);
            }
        }

        if (animated)
            ExtendPreloads(dst, map.Values);

        using var cab = new MemoryStream();
        dst.Assets.file.Write(new AssetsFileWriter(cab));

        var nodes = new List<(string Name, uint Flags, UnityFsBlockWriter Body)>();
        for (int i = 0; i < files.Count; i++)
        {
            var blocks = new UnityFsBlockWriter();
            dst.Container.file.GetFileRange(i, out _, out long size);
            blocks.Append(i == 0 ? cab.ToArray() : dst.ReadNode(files[i], 0, checked((int)size)));
            nodes.Add((files[i], dst.Container.file.BlockAndDirInfo.DirectoryInfos[i].Flags, blocks));
        }

        if (pixels.Length > 0)
            nodes.Add((stream, 0, pixels));

        return UnityFsBlockWriter.Build(nodes, dst.Assets.file.Metadata.UnityVersion);
    }

    private static void ExtendPreloads(BundleSession dst, IEnumerable<long> objects)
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
            var present = range
                .Where(p => p["m_FileID"].AsInt == 0)
                .Select(p => p["m_PathID"].AsLong)
                .ToHashSet();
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

    private static void RemapPointers(AssetTypeValueField field, Dictionary<long, long> map)
    {
        if (field.TypeName.StartsWith("PPtr<", StringComparison.Ordinal))
        {
            long id = field["m_PathID"].AsLong;
            if (id == 0) return;
            if (field["m_FileID"].AsInt != 0 || !map.TryGetValue(id, out var target))
                throw new InvalidDataException($"无法映射动画引用 {field.TypeName} {id}");
            field["m_PathID"].AsLong = target;
            return;
        }
        foreach (var child in field.Children) RemapPointers(child, map);
    }

    private static void ConvertTexture(
        BundleSession src,
        BundleSession dst,
        AssetFileInfo from,
        AssetFileInfo to,
        UnityFsBlockWriter pixels,
        string stream)
    {
        var s = src.Field(from);
        var t = dst.Field(to);
        int w = s["m_Width"].AsInt;
        int h = s["m_Height"].AsInt;
        if (w <= 0 || h <= 0 || (long)w * h > MaxTexturePixels)
            throw new InvalidDataException("纹理尺寸超出限制");

        var sd = s["m_StreamData"];
        byte[] raw = sd["size"].AsUInt > 0
            ? src.ReadNode(sd["path"].AsString.Split('/').Last(), sd["offset"].AsLong, checked((int)sd["size"].AsUInt))
            : s["image data"].AsByteArray;

        int format = s["m_TextureFormat"].AsInt;
        int blocks = ((w + 3) / 4) * ((h + 3) / 4);
        int required = format switch
        {
            10 => blocks * 8,
            12 or 25 => blocks * 16,
            4 => w * h * 4,
            _ => 0,
        };
        if (raw.Length < required)
            throw new InvalidDataException("纹理流长度不足");

        byte[] rgba;
        switch (format)
        {
            case 25: Bc7.Decompress(raw, w, h, out rgba); break;
            case 10: Bc1.Decompress(raw, w, h, out rgba); break;
            case 12: Bc3.Decompress(raw, w, h, out rgba); break;
            case 4: rgba = raw.AsSpan(0, required).ToArray(); break;
            default: throw new InvalidDataException("暂不支持此 Windows 纹理格式：" + format);
        }

        // AssetRipper.TextureDecoder 1.3.0 outputs BGRA32; swap R and B for Unity RGBA32.
        if (format != 4)
        {
            for (int i = 0; i < rgba.Length; i += 4)
                (rgba[i], rgba[i + 2]) = (rgba[i + 2], rgba[i]);
        }

        t["m_Width"].AsInt = w;
        t["m_Height"].AsInt = h;
        t["m_TextureFormat"].AsInt = 4;
        t["m_MipCount"].AsInt = 1;
        t["m_CompleteImageSize"].AsUInt = (uint)rgba.Length;

        var dest = t["m_StreamData"];
        dest["path"].AsString = $"archive:/{dst.Container.file.GetAllFileNames()[0]}/{stream}";
        dest["offset"].AsULong = (ulong)pixels.Length;
        dest["size"].AsUInt = (uint)rgba.Length;
        t["image data"].AsByteArray = Array.Empty<byte>();

        pixels.Append(rgba);
        to.SetNewData(t);
    }
}
