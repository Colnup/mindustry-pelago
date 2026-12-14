#!/usr/bin/env python3
"""Package apworld/mindustry into dist/mindustry.apworld without an Archipelago source checkout.

Does what Archipelago's "Build APWorlds" component does: zips the world folder (minus .apignore'd tests and
caches) and adds the container version fields to archipelago.json."""
import json
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WORLD = ROOT / "apworld/mindustry"
OUT = ROOT / "dist/mindustry.apworld"
CONTAINER_VERSION = 7  # worlds/Files.py container_version in Archipelago 0.6.x
SKIP_DIRS = {"test", "__pycache__"}


def main() -> None:
    manifest = json.loads((WORLD / "archipelago.json").read_text())
    manifest["version"] = CONTAINER_VERSION
    manifest["compatible_version"] = CONTAINER_VERSION
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(OUT, "w", zipfile.ZIP_DEFLATED) as zf:
        for path in sorted(WORLD.rglob("*")):
            rel = path.relative_to(WORLD)
            if path.is_dir() or rel.parts[0] in SKIP_DIRS or "__pycache__" in rel.parts or path.suffix == ".pyc":
                continue
            if rel.name in ("archipelago.json", ".apignore"):
                continue
            zf.write(path, f"mindustry/{rel.as_posix()}")
        zf.writestr("mindustry/archipelago.json", json.dumps(manifest))
        zf.write(ROOT / "LICENSE", "mindustry/LICENSE")
    print(f"built {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
