"""Run the FontMod logic tests against the same SDK DLL as the Android build."""
import argparse
from pathlib import Path
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument('--sdk', type=Path, required=True, help='Official CesiumLoader SDK DLL')
args = parser.parse_args()
if not args.sdk.is_file():
    raise SystemExit(f'SDK DLL not found: {args.sdk}')

project = Path(__file__).with_name('FontMod.Tests.csproj').resolve()
subprocess.run([
    'dotnet', 'test', str(project), '-c', 'Release', '--nologo',
    '-p:CesiumSdkDll=' + str(args.sdk.resolve()),
], check=True)
