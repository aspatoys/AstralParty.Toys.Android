using AssetsTools.NET;

namespace AspaToys.Runtime.Resources;

/// <summary>Writes UnityFS v8 containers using independent 128 KiB LZ4 blocks.</summary>
internal sealed class UnityFsBlockWriter
{
    private const int ChunkSize = 131072;

    private readonly MemoryStream _data = new();
    private readonly List<(int Raw, int Stored, ushort Flags)> _blocks = new();

    public long Length { get; private set; }

    public void Append(byte[] bytes)
    {
        for (int start = 0; start < bytes.Length; start += ChunkSize)
        {
            int size = Math.Min(ChunkSize, bytes.Length - start);
            var packed = LZ4ps.LZ4Codec.Encode32(bytes, start, size);
            bool compressed = packed.Length < size;
            if (compressed) _data.Write(packed);
            else _data.Write(bytes, start, size);
            _blocks.Add((size, compressed ? packed.Length : size, (ushort)(compressed ? 2 : 0)));
            Length += size;
        }
    }

    public static byte[] Build(List<(string Name, uint Flags, UnityFsBlockWriter Body)> nodes, string unityVersion)
    {
        using var metadata = new MemoryStream();
        var m = new AssetsFileWriter(metadata) { BigEndian = true };
        m.Write(new byte[16]);
        m.Write(nodes.Sum(n => n.Body._blocks.Count));
        foreach (var node in nodes)
        {
            foreach (var block in node.Body._blocks)
            {
                m.Write(block.Raw);
                m.Write(block.Stored);
                m.Write(block.Flags);
            }
        }

        m.Write(nodes.Count);
        long offset = 0;
        foreach (var node in nodes)
        {
            m.Write(offset);
            m.Write(node.Body.Length);
            m.Write(node.Flags);
            m.WriteNullTerminated(node.Name);
            offset += node.Body.Length;
        }

        using var output = new MemoryStream();
        var w = new AssetsFileWriter(output) { BigEndian = true };
        w.WriteNullTerminated("UnityFS");
        w.Write(8);
        w.WriteNullTerminated("5.x.x");
        w.WriteNullTerminated(unityVersion);
        long sizeAt = output.Position;
        w.Write(0L);
        w.Write((int)metadata.Length);
        w.Write((int)metadata.Length);
        w.Write(0x240);
        while (output.Position % 16 != 0) w.Write((byte)0);
        metadata.WriteTo(output);
        while (output.Position % 16 != 0) w.Write((byte)0);
        foreach (var node in nodes) node.Body._data.WriteTo(output);
        output.Position = sizeAt;
        w.Write(output.Length);
        return output.ToArray();
    }
}
