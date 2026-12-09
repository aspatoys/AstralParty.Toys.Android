using AssetsTools.NET;

namespace AspaToys.Runtime.Resources;

internal static class SkillAssetConverter
{
    public static void Replace(
        AssetsFile source,
        AssetsFile target,
        AssetFileInfo from,
        AssetFileInfo to,
        AssetTypeValueField data,
        AssetTypeValueField original,
        IReadOnlyDictionary<long, long> objects)
    {
        string name = data["m_Name"].AsString;
        var sourceScript = data["m_Script"];
        var targetScript = original["m_Script"];
        int sourceSlot = sourceScript["m_FileID"].AsInt;
        int targetSlot = targetScript["m_FileID"].AsInt;
        long scriptId = sourceScript["m_PathID"].AsLong;

        if (source.Header.Version != target.Header.Version ||
            source.Header.Endianness != target.Header.Endianness ||
            !source.Metadata.TypeTreeEnabled ||
            !target.Metadata.TypeTreeEnabled ||
            !SameLayout(source.Metadata.TypeTreeTypes[from.TypeIdOrIndex], target.Metadata.TypeTreeTypes[to.TypeIdOrIndex]) ||
            scriptId == 0 ||
            scriptId != targetScript["m_PathID"].AsLong ||
            sourceSlot <= 0 || sourceSlot > source.Metadata.Externals.Count ||
            targetSlot <= 0 || targetSlot > target.Metadata.Externals.Count)
            throw new InvalidDataException($"技能资源 {name} 的 Windows 和安卓脚本结构不兼容");

        // Verify the reader and writer preserve the complete object, including managed references.
        source.Reader.Position = from.GetAbsoluteByteOffset(source);
        var bytes = source.Reader.ReadBytes(checked((int)from.ByteSize));
        if (!bytes.AsSpan().SequenceEqual(data.WriteToByteArray(source.Header.Endianness)))
            throw new InvalidDataException($"无法完整读取并重写技能资源 {name}");

        RemapReferences(data, sourceScript);
        sourceScript["m_FileID"].AsInt = targetSlot;
        to.SetNewData(data.WriteToByteArray(target.Header.Endianness));

        void RemapReferences(AssetTypeValueField field, AssetTypeValueField script)
        {
            if (ReferenceEquals(field, script)) return;
            if (field.TypeName.StartsWith("PPtr<", StringComparison.Ordinal))
            {
                long pathId = field["m_PathID"].AsLong;
                if (pathId == 0) return;
                int fileId = field["m_FileID"].AsInt;
                if (fileId == 0 && objects.TryGetValue(pathId, out long mapped))
                {
                    field["m_PathID"].AsLong = mapped;
                    return;
                }
                throw new InvalidDataException($"技能资源 {name} 的对象引用无法映射（{fileId}, {pathId}）");
            }

            if (field.Value?.ValueType == AssetValueType.ManagedReferencesRegistry)
            {
                foreach (var reference in field.AsManagedReferencesRegistry.references)
                {
                    if (reference.data == null || reference.data.IsDummy) continue;
                    var definition = source.Metadata.RefTypes.SingleOrDefault(t => Equals(t.TypeReference, reference.type));
                    var androidDefinition = target.Metadata.RefTypes.SingleOrDefault(t => Equals(t.TypeReference, reference.type));
                    if (!SameLayout(definition, androidDefinition))
                        throw new InvalidDataException($"技能资源 {name} 的托管引用类型 {reference.type.ClassName} 不兼容");
                    RemapReferences(reference.data, script);
                }
            }

            foreach (var child in field.Children) RemapReferences(child, script);
        }
    }

    private static bool SameLayout(TypeTreeType? source, TypeTreeType? target)
    {
        if (source?.Nodes is not { Count: > 0 } sourceNodes ||
            target?.Nodes is not { Count: > 0 } targetNodes ||
            sourceNodes.Count != targetNodes.Count)
            return false;

        // Unity versions can have different type hashes for the same serialized layout.
        for (int i = 0; i < sourceNodes.Count; i++)
        {
            var a = sourceNodes[i];
            var b = targetNodes[i];
            if (a.Level != b.Level ||
                a.ByteSize != b.ByteSize ||
                a.Version != b.Version ||
                a.TypeFlags != b.TypeFlags ||
                a.MetaFlags != b.MetaFlags ||
                a.RefTypeHash != b.RefTypeHash ||
                a.GetTypeString(source.StringBufferBytes, TypeTreeType.COMMON_STRING_TABLE) !=
                b.GetTypeString(target.StringBufferBytes, TypeTreeType.COMMON_STRING_TABLE) ||
                a.GetNameString(source.StringBufferBytes, TypeTreeType.COMMON_STRING_TABLE) !=
                b.GetNameString(target.StringBufferBytes, TypeTreeType.COMMON_STRING_TABLE))
                return false;
        }
        return true;
    }
}
