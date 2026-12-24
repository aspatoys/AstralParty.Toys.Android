"""Build the in-game overlay without replacing the official SDK or game payload."""
import argparse
import json
import re
from pathlib import Path
import shutil
import subprocess
from zipfile import ZIP_DEFLATED, ZipFile

ROOT = Path(__file__).resolve().parent
parser = argparse.ArgumentParser()
parser.add_argument('--refs', required=True, type=Path, help='Game reference DLL directory')
parser.add_argument('--tools', type=Path, help='Optional csc/tasks + netstandard/build tool directory')
selection = parser.add_mutually_exclusive_group()
selection.add_argument('--overlay-only', action='store_true', help='Rebuild only the overlay; keep the shipped API, speed adapter and camera unchanged')
selection.add_argument('--overlay-and-api-only', action='store_true', help='Rebuild the overlay and its Android API; retain the speed, camera and card adapters')
selection.add_argument('--fontmod-only', action='store_true', help='Build and package the market AndroidFontMod zip without syncing APK assets')
parser.add_argument('--sdk', type=Path, help='Optional official SDK DLL path')
args = parser.parse_args()
ui_only = args.overlay_only or args.overlay_and_api_only
assets = ROOT.parent / 'app/src/main/assets/cesium'
sdk = args.sdk or assets / 'sdk/CesiumLoader.SDK.dll'
out = ROOT.parent / ('build/fontmod' if args.fontmod_only else 'build/builtin-overlay')
out.mkdir(parents=True, exist_ok=True)

if args.tools:
    standard = list((args.tools / 'netstandard/build/netstandard2.0/ref').glob('*.dll'))
    if not standard:
        raise SystemExit('Missing netstandard2.0 reference assemblies')
    compiler = args.tools / 'csc/tasks/netcore/bincore/csc.dll'
    def compile_mod(name, references, warnings_as_errors=False):
        target = out / (name + '.dll')
        options = ['-nologo', '-nostdlib+', '-langversion:latest', '-deterministic+', '-target:library', '-out:' + str(target)]
        if warnings_as_errors:
            options.append('-warnaserror+')
        options += ['-r:' + str(p.resolve()) for p in standard + references]
        options += [str(p) for p in (ROOT / name).glob('*.cs')]
        response = out / (name + '.rsp')
        response.write_text('\n'.join('"' + value + '"' for value in options), encoding='utf-8')
        subprocess.run(['dotnet', str(compiler), '@' + str(response)], check=True)
        return target
if args.fontmod_only:
    source = ROOT / 'AndroidFontMod'
    if args.tools:
        dll = compile_mod('AndroidFontMod', [sdk, args.refs / 'UnityEngine.CoreModule.dll',
                                     args.refs / 'AstralParty.Runtime.dll'], warnings_as_errors=True)
    else:
        subprocess.run(['dotnet', 'build', str(source), '-c', 'Release', '--nologo',
                        '-p:GameRefs=' + str(args.refs.resolve()),
                        '-p:CesiumSdkDll=' + str(sdk.resolve())], check=True)
        dll = source / 'bin/Release/netstandard2.0/AndroidFontMod.dll'

    version = json.loads((source / 'AndroidFontMod.json').read_text(encoding='utf-8'))['version']
    package = ROOT.parent / 'out' / f'AndroidFontMod-{version}.zip'
    package.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(package, 'w', compression=ZIP_DEFLATED) as archive:
        archive.write(dll, 'AndroidFontMod/AndroidFontMod.dll')
        for name in ('AndroidFontMod.json', 'config.json', 'README.md'):
            archive.write(source / name, f'AndroidFontMod/{name}')
        archive.write(ROOT.parent / 'LICENSE', 'AndroidFontMod/licenses/AGPL-3.0.txt')
        archive.write(source / 'licenses/NOTICE.txt', 'AndroidFontMod/licenses/NOTICE.txt')
    print(f'Built {dll} with no warnings')
    print(f'Packaged {package}')
    raise SystemExit(0)

if args.tools:
    api = assets / 'CesiumLoader.Mobile.API.dll' if args.overlay_only else compile_mod('CesiumLoader.Mobile.API', [args.refs / 'UnityEngine.CoreModule.dll'])
    overlay = compile_mod('CesiumOverlayMod', [sdk, api] + [args.refs / name for name in (
        'UnityEngine.CoreModule.dll', 'AstralParty.Runtime.dll')])
    if not ui_only:
        speed = compile_mod('SpeedHackMod', [sdk, overlay, args.refs / 'UnityEngine.CoreModule.dll'])
        camera = compile_mod('FreeCameraMod', [sdk, args.refs / 'UnityEngine.CoreModule.dll', args.refs / 'AstralParty.Runtime.dll'])
        card = compile_mod('CardSkinMod', [sdk] + [args.refs / name for name in (
            'UnityEngine.CoreModule.dll', 'AstralParty.Runtime.dll', 'UniTask.dll',
            'Google.Protobuf.Runtime.dll')])
        character = compile_mod('CharacterSkinMod', [sdk] + [args.refs / name for name in (
            'UnityEngine.CoreModule.dll', 'AstralParty.Runtime.dll', 'UniTask.dll',
            'Google.Protobuf.Runtime.dll', 'Unity.Addressables.dll', 'Unity.ResourceManager.dll')])
        language = compile_mod('LanguageUnlockMod', [sdk] + [args.refs / name for name in (
            'UnityEngine.CoreModule.dll', 'AstralParty.Runtime.dll', 'UniTask.dll',
            'Google.Protobuf.Runtime.dll', 'Unity.Addressables.dll', 'Unity.ResourceManager.dll')])
else:
    project = 'CesiumOverlayMod' if ui_only else 'SpeedHackMod'
    subprocess.run(['dotnet', 'build', str(ROOT / project), '-c', 'Release', '--nologo',
                    '-p:GameRefs=' + str(args.refs.resolve()), '-p:CesiumSdkDll=' + str(sdk.resolve())], check=True)
    compiled = ROOT / 'CesiumOverlayMod/bin/Release/netstandard2.0'
    api, overlay = compiled / 'CesiumLoader.Mobile.API.dll', compiled / 'CesiumOverlayMod.dll'
    if not ui_only:
        speed = ROOT / 'SpeedHackMod/bin/Release/netstandard2.0/SpeedHackMod.dll'
        subprocess.run(['dotnet', 'build', str(ROOT / 'FreeCameraMod'), '-c', 'Release', '--nologo', '-p:GameRefs=' + str(args.refs.resolve()), '-p:CesiumSdkDll=' + str(sdk.resolve())], check=True)
        camera = ROOT / 'FreeCameraMod/bin/Release/netstandard2.0/FreeCameraMod.dll'
        subprocess.run(['dotnet', 'build', str(ROOT / 'CardSkinMod'), '-c', 'Release', '--nologo', '-p:GameRefs=' + str(args.refs.resolve()), '-p:CesiumSdkDll=' + str(sdk.resolve())], check=True)
        card = ROOT / 'CardSkinMod/bin/Release/netstandard2.0/CardSkinMod.dll'
        subprocess.run(['dotnet', 'build', str(ROOT / 'CharacterSkinMod'), '-c', 'Release', '--nologo', '-p:GameRefs=' + str(args.refs.resolve()), '-p:CesiumSdkDll=' + str(sdk.resolve())], check=True)
        character = ROOT / 'CharacterSkinMod/bin/Release/netstandard2.0/CharacterSkinMod.dll'
        subprocess.run(['dotnet', 'build', str(ROOT / 'LanguageUnlockMod'), '-c', 'Release', '--nologo', '-p:GameRefs=' + str(args.refs.resolve()), '-p:CesiumSdkDll=' + str(sdk.resolve())], check=True)
        language = ROOT / 'LanguageUnlockMod/bin/Release/netstandard2.0/LanguageUnlockMod.dll'

# The Android game's stripped runtime fails to load the entire method even when
# a reference to a missing type is only in an error branch (before the first UI frame).
overlay_bytes = overlay.read_bytes()
for stripped_type in ('InvalidDataException', 'StringInfo'):
    if stripped_type.encode() + b'\0' in overlay_bytes:
        raise SystemExit(f'CesiumOverlayMod references {stripped_type}, unavailable on Android')

staged = out / 'assets'
target = staged / 'mods/CesiumOverlayMod'
target.mkdir(parents=True, exist_ok=True)
if not args.overlay_only:
    shutil.copy2(api, staged / 'CesiumLoader.Mobile.API.dll')
shutil.copy2(overlay, target / overlay.name)
shutil.copy2(ROOT / 'CesiumOverlayMod/overlay.png', target / 'overlay.png')
entry = (ROOT / 'CesiumOverlayMod/ModEntry.cs').read_text(encoding='utf-8')
overlay_version = re.search(r'const string OverlayVersion = "([0-9.]+)"', entry).group(1)
icons = target / 'icons'
icons.mkdir(parents=True, exist_ok=True)
for icon in (ROOT / 'CesiumOverlayMod/icons').glob('*.png'):
    shutil.copy2(icon, icons / icon.name)
(target / 'CesiumOverlayMod.json').write_text(json.dumps({
    'id': 'CesiumOverlayMod', 'name': 'Cesium Android FloatingWindow', 'version': overlay_version,
    'author': 'TenkinMori/囚鱼玖',
    'description': '为CesiumLoader安卓端定制的悬浮窗口',
    'sdkVersion': '2.8.6', 'permissions': 141, 'platforms': ['android'],
    'dependencies': [],
}, ensure_ascii=False), encoding='utf-8')
licenses = target / 'licenses'
licenses.mkdir(exist_ok=True)
if ui_only:
    # Preserve the exact already-shipped notices, including their original line endings.
    shutil.copytree(assets / 'mods/CesiumOverlayMod/licenses', licenses, dirs_exist_ok=True)
else:
    for license in (ROOT / 'licenses').glob('*'):
        shutil.copy2(license, licenses / license.name)
    shutil.copy2(ROOT.parent / 'LICENSE', licenses / 'Cesium-Android-Direct-AGPL-3.0.txt')
if not ui_only:
    speed_target = staged / 'mods/SpeedHackMod'
    speed_target.mkdir(parents=True, exist_ok=True)
    shutil.copy2(speed, speed_target / 'SpeedHackMod.dll')
    (speed_target / 'SpeedHackMod.json').write_text(json.dumps({
        'id': 'SpeedHackMod', 'name': '变速（仅悬浮窗控制）', 'version': '2.5.5-android-panel',
        'author': 'Cesium Android',
        'description': '每次启动保持 1 倍，忽略历史倍率和键盘热键，仅通过游戏内悬浮窗控制。',
        'sdkVersion': '2.8.6', 'permissions': 132, 'dependencies': [],
    }, ensure_ascii=False), encoding='utf-8')
    shutil.copytree(licenses, speed_target / 'licenses', dirs_exist_ok=True)
    camera_target = staged / 'mods/FreeCameraMod'
    camera_target.mkdir(parents=True, exist_ok=True)
    shutil.copy2(camera, camera_target / 'FreeCameraMod.dll')
    (camera_target / 'FreeCameraMod.json').write_text(json.dumps({
        'id': 'FreeCameraMod', 'name': '自由相机（双指缩放）', 'version': '2.7.2-android-pinch',
        'author': 'Cesium Android', 'description': '仅双指距离变化缩放；双指平移和扭转不旋转镜头。',
        'sdkVersion': '2.8.6', 'permissions': 97, 'dependencies': []
    }, ensure_ascii=False), encoding='utf-8')
    shutil.copytree(licenses, camera_target / 'licenses', dirs_exist_ok=True)
    card_target = staged / 'mods/CardSkinMod'
    card_target.mkdir(parents=True, exist_ok=True)
    shutil.copy2(card, card_target / 'CardSkinMod.dll')
    shutil.copy2(ROOT / 'CardSkinMod/CardSkinMod.json', card_target / 'CardSkinMod.json')
    language_target = staged / 'mods/LanguageUnlockMod'
    language_target.mkdir(parents=True, exist_ok=True)
    shutil.copy2(language, language_target / 'LanguageUnlockMod.dll')
    shutil.copy2(ROOT / 'LanguageUnlockMod/LanguageUnlockMod.json', language_target / 'LanguageUnlockMod.json')
    shutil.copy2(ROOT / 'LanguageUnlockMod/README.md', language_target / 'README.md')
    shutil.copytree(ROOT / 'LanguageUnlockMod/data', language_target / 'data', dirs_exist_ok=True)
shutil.copytree(staged, assets, dirs_exist_ok=True)
if not ui_only:
    # 角色皮肤不随加载器自动部署（不进 staged，也就不进手机端托管载荷），
    # 只在「自定义 → 角色」启用方案或手动安装时由工具箱写入游戏。
    optional = assets / 'optional/CharacterSkinMod'
    if optional.exists():
        shutil.rmtree(optional)
    optional.mkdir(parents=True)
    shutil.copy2(character, optional / 'CharacterSkinMod.dll')
    for name in ('CharacterSkinMod.json', 'config.json', 'README.md'):
        shutil.copy2(ROOT / 'CharacterSkinMod' / name, optional / name)
print('Bundled overlay and Android API (existing speed, camera and card adapters retained).' if args.overlay_and_api_only else 'Bundled overlay only (existing API, speed adapter and camera retained).' if args.overlay_only else 'Bundled AndroidApi, overlay and panel-only speed adapter (official SDK retained).')
