"""Checks that the mod and the apworld carry the same version, and that it matches a release tag if one is given.

Usage: python3 tools/check_versions.py [tag]      (tag like v0.1.0)
Prints the version on success.
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def main() -> int:
    hjson = (ROOT / "mod/assets/mod.hjson").read_text(encoding="utf-8")
    match = re.search(r'^version:\s*"?([^"\s]+)"?\s*$', hjson, re.MULTILINE)
    if not match:
        print("mod/assets/mod.hjson has no version")
        return 1
    mod_version = match.group(1)
    world_version = json.loads((ROOT / "apworld/mindustry/archipelago.json").read_text(encoding="utf-8"))["world_version"]

    errors = []
    if mod_version != world_version:
        errors.append(f"mod.hjson version {mod_version} != archipelago.json world_version {world_version}")
    if len(sys.argv) > 1:
        tag = sys.argv[1].removeprefix("refs/tags/")
        if tag.removeprefix("v") != mod_version:
            errors.append(f"tag {tag} does not match version {mod_version}")
    for error in errors:
        print(error)
    if errors:
        return 1
    print(mod_version)
    return 0


if __name__ == "__main__":
    sys.exit(main())
