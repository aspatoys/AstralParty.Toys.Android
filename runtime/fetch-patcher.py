"""Download and SHA-256-verify CesiumLoader.Mobile.Patcher NuGet package into runtime/.nuget-local."""
from __future__ import annotations

import argparse
import hashlib
from pathlib import Path
import sys
import urllib.request

PACKAGE_ID = "CesiumLoader.Mobile.Patcher"
PACKAGE_VERSION = "5.0.0"
PACKAGE_SHA256 = "c32697ab6e014bc1cfbcb5eec12fb66c66904c2722522708b6be844348bb08fd"
TAG = f"modloader-{PACKAGE_VERSION}"
FILE_NAME = f"{PACKAGE_ID}.{PACKAGE_VERSION}.nupkg"
URLS = (
    f"https://github.com/higashitaniyume/CesiumLoader/releases/download/{TAG}/{FILE_NAME}",
    f"https://cnb.cool/aspatoys/CesiumLoader/-/releases/download/{TAG}/{FILE_NAME}",
)

DEFAULT_FEED_DIR = Path(__file__).resolve().parent / ".nuget-local"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(64 * 1024):
            h.update(chunk)
    return h.hexdigest().lower()


def ensure_patcher(feed_dir: Path = DEFAULT_FEED_DIR) -> Path:
    feed_dir = feed_dir.resolve()
    feed_dir.mkdir(parents=True, exist_ok=True)
    target = feed_dir / FILE_NAME
    if target.is_file() and sha256_file(target) == PACKAGE_SHA256:
        print(f"Using cached {target} (SHA-256 verified)")
        return target

    tmp = target.with_suffix(".nupkg.part")
    errors: list[str] = []
    for url in URLS:
        try:
            print(f"Downloading {url} ...")
            req = urllib.request.Request(url, headers={"User-Agent": "AstralParty.Toys.Android-build"})
            with urllib.request.urlopen(req, timeout=60) as resp, tmp.open("wb") as out:
                while chunk := resp.read(64 * 1024):
                    out.write(chunk)
            actual = sha256_file(tmp)
            if actual != PACKAGE_SHA256:
                raise RuntimeError(f"SHA-256 mismatch: expected {PACKAGE_SHA256}, got {actual}")
            tmp.replace(target)
            print(f"Verified {target} ({target.stat().st_size:,} B)")
            return target
        except Exception as err:
            errors.append(f"{url}: {err}")
            if tmp.exists():
                tmp.unlink()
    raise SystemExit("Failed to fetch CesiumLoader.Mobile.Patcher:\n" + "\n".join(errors))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=DEFAULT_FEED_DIR)
    args = parser.parse_args()
    ensure_patcher(args.out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
