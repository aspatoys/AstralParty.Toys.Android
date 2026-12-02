import { dotnet } from './dotnet.js';

const assembly = 'CacheAssemblyPatcher.dll';
let output;
globalThis.patchStatus = null;
globalThis.patchChunk = (start, length) => {
    const bytes = output.subarray(start, start + length);
    let binary = '';
    for (let offset = 0; offset < bytes.length; offset += 8192)
        binary += String.fromCharCode(...bytes.subarray(offset, offset + 8192));
    return btoa(binary);
};

try {
    const [config, input, options] = await Promise.all([
        fetch('./mono-config.json').then(r => { if (!r.ok) throw Error('Missing runtime config'); return r.json(); }),
        fetch('./runtime-input').then(r => { if (!r.ok) throw Error('Missing assembly'); return r.arrayBuffer(); }),
        fetch('./runtime-options.json').then(r => { if (!r.ok) throw Error('Missing game target'); return r.json(); }),
    ]);
    const runtime = await dotnet.withConfig(config).create();
    const exports = await runtime.getAssemblyExports(assembly);
    let target = '';
    if (options.resource) {
        const converter = exports.Cesium.CachePatcher.ResourceConversion;
        const catalog = await fetch('./catalog-input');
        if (!catalog.ok) throw Error('无法读取安卓资源目录');
        const source = new Uint8Array(input);
        const [hash, bundle, location] = converter.Resolve(source, new Uint8Array(await catalog.arrayBuffer())).split('|');
        const query = new URLSearchParams({ hash, bundle, apk: location === 'apk' ? '1' : '0' });
        const original = await fetch('./original-input?' + query);
        if (!original.ok) throw Error('无法读取安卓原包 ' + hash);
        output = converter.ConvertPack(source, new Uint8Array(await original.arrayBuffer()));
        target = hash;
    } else {
        output = exports.Cesium.CachePatcher.AssemblyPatch.Patch(new Uint8Array(input), options.package, options.reference);
    }
    globalThis.patchStatus = { size: output.length, target };
} catch (error) {
    const message = String(error.message || error);
    const unsupported = message.includes('CESIUM_UNSUPPORTED_RUNTIME: ');
    globalThis.patchStatus = { error: message.slice(0, 700), unsupported };
}
