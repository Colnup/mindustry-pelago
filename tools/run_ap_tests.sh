#!/bin/sh
# Run Archipelago's generic world tests plus the Mindustry world tests, for Mindustry only.
# Usage: tools/run_ap_tests.sh /path/to/Archipelago-source   (with its Python environment active)
set -e
AP="${1:?path to an Archipelago source checkout}"
HERE="$(cd "$(dirname "$0")/.." && pwd)"
ln -sfn "$HERE/apworld/mindustry" "$AP/worlds/mindustry"
cd "$AP"
AP_TEST_WORLDS=mindustry SKIP_REQUIREMENTS_UPDATE=1 python -m pytest -q -p no:cacheprovider test/general test/webhost/test_docs.py worlds/mindustry/test
