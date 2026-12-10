using AssetsTools.NET;
using AssetsTools.NET.Extra;

namespace AspaToys.Runtime.Resources;

internal sealed class BundleSession : IDisposable
{
    public AssetsManager Manager { get; } = new();
    public BundleFileInstance Container { get; }
    public AssetsFileInstance Assets { get; }
    public Dictionary<(int TypeId, string Name), List<AssetFileInfo>> Names { get; } = new();
    public string LogicalName { get; }

    public BundleSession(byte[] input)
    {
        Container = Manager.LoadBundleFile(new MemoryStream(input), "input.bundle", true);
        Assets = Manager.LoadAssetsFileFromBundle(Container, 0);

        foreach (var obj in Assets.file.AssetInfos)
        {
            if (obj.TypeId is not (28 or 213 or 74 or 114 or 142)) continue;
            string name;
            if (obj.TypeId == 142)
            {
                name = Field(obj)["m_Name"].AsString;
            }
            else
            {
                var reader = Assets.file.Reader;
                reader.Position = obj.GetAbsoluteByteOffset(Assets.file);
                // Player-layout MonoBehaviour: game object, enabled + padding, script.
                if (obj.TypeId == 114) reader.Position += 28;
                name = reader.ReadCountStringInt32();
            }

            var key = (obj.TypeId, name);
            if (!Names.TryGetValue(key, out var group))
                Names[key] = group = new List<AssetFileInfo>();
            group.Add(obj);
        }

        LogicalName = Path.GetFileNameWithoutExtension(Names.Keys.Single(k => k.TypeId == 142).Name);
    }

    public AssetTypeValueField Field(AssetFileInfo obj) => Manager.GetBaseField(Assets, obj);

    public byte[] ReadNode(string name, long offset, int length)
    {
        var file = Container.file;
        int idx = file.GetAllFileNames().IndexOf(name);
        if (idx < 0) throw new InvalidDataException("缺少流文件 " + name);
        file.GetFileRange(idx, out long start, out long size);
        if (offset < 0 || length < 0 || offset > size - length)
            throw new InvalidDataException("纹理流越界");
        file.DataReader.Position = start + offset;
        return file.DataReader.ReadBytes(length);
    }

    public void Dispose() => Manager.UnloadAll();
}
