using AssetsTools.NET;
using AssetsTools.NET.Extra;
using System.Text;

namespace Cesium.CachePatcher;

// Write UnityFS by independent LZ4 blocks. Keep only one decoded texture in memory.
internal sealed class BundleBlocks
{
    internal readonly MemoryStream Data = new();
    private readonly List<(int raw, int stored, ushort flags)> blocks = new();
    internal long Length { get; private set; }

    internal void Append(byte[] bytes)
    {
        for (int start = 0; start < bytes.Length; start += 131072)
        {
            int size = Math.Min(131072, bytes.Length - start);
            var packed = LZ4ps.LZ4Codec.Encode32(bytes, start, size);
            bool compressed = packed.Length < size;
            if (compressed) Data.Write(packed); else Data.Write(bytes, start, size);
            blocks.Add((size, compressed ? packed.Length : size, (ushort)(compressed ? 2 : 0)));
            Length += size;
        }
    }

    internal static byte[] Build(List<(string name, uint flags, BundleBlocks body)> nodes, string unity)
    {
        using var metadata = new MemoryStream();
        var m = new AssetsFileWriter(metadata) { BigEndian = true };
        m.Write(new byte[16]);
        m.Write(nodes.Sum(n => n.body.blocks.Count));
        foreach (var node in nodes)
            foreach (var block in node.body.blocks) { m.Write(block.raw); m.Write(block.stored); m.Write(block.flags); }
        m.Write(nodes.Count);
        long offset = 0;
        foreach (var node in nodes)
        {
            m.Write(offset); m.Write(node.body.Length); m.Write(node.flags); m.WriteNullTerminated(node.name);
            offset += node.body.Length;
        }
        using var output = new MemoryStream();
        var w = new AssetsFileWriter(output) { BigEndian = true };
        w.WriteNullTerminated("UnityFS"); w.Write(8); w.WriteNullTerminated("5.x.x"); w.WriteNullTerminated(unity);
        long sizeAt = output.Position;
        w.Write(0L); w.Write((int)metadata.Length); w.Write((int)metadata.Length); w.Write(0x240);
        while (output.Position % 16 != 0) w.Write((byte)0);
        metadata.WriteTo(output);
        while (output.Position % 16 != 0) w.Write((byte)0);
        foreach (var node in nodes) node.body.Data.WriteTo(output);
        output.Position = sizeAt;
        w.Write(output.Length);
        return output.ToArray();
    }
}
