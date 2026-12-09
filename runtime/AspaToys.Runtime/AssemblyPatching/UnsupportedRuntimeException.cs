namespace AspaToys.Runtime.AssemblyPatching;

internal sealed class UnsupportedRuntimeException : Exception
{
    public UnsupportedRuntimeException(string message) : base(message) { }
    public UnsupportedRuntimeException(string message, Exception innerException) : base(message, innerException) { }
}
