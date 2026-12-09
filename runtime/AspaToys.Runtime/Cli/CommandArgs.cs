namespace AspaToys.Runtime.Cli;

internal sealed class CommandArgs
{
    private readonly Dictionary<string, string> _options = new(StringComparer.Ordinal);
    private readonly HashSet<string> _flags = new(StringComparer.Ordinal);

    private CommandArgs() { }

    public static CommandArgs Parse(ReadOnlySpan<string> args, IReadOnlySet<string> flagNames)
    {
        var parsed = new CommandArgs();
        for (int i = 0; i < args.Length; i++)
        {
            var token = args[i];
            if (!token.StartsWith("--", StringComparison.Ordinal) || token.Length <= 2)
                throw new UsageException($"未知参数：{token}");

            if (flagNames.Contains(token))
            {
                parsed._flags.Add(token);
                continue;
            }

            if (i + 1 >= args.Length)
                throw new UsageException($"参数 {token} 缺少取值");

            parsed._options[token] = args[++i];
        }
        return parsed;
    }

    public string Require(string name)
    {
        if (!_options.TryGetValue(name, out var value) || string.IsNullOrWhiteSpace(value))
            throw new UsageException($"缺少必需参数 {name}");
        return value;
    }

    public bool HasFlag(string name) => _flags.Contains(name);
}

internal sealed class UsageException(string message) : Exception(message);
