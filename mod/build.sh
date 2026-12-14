#!/bin/sh
# Builds build/archipelago-mindustry.jar against the game's desktop.jar.
# MINDUSTRY_JAR may point at desktop.jar / Mindustry.jar; otherwise the Steam install is used.
set -e
cd "$(dirname "$0")"
JAR="${MINDUSTRY_JAR:-$HOME/.local/share/Steam/steamapps/common/Mindustry/jre/desktop.jar}"
[ -f "$JAR" ] || { echo "Set MINDUSTRY_JAR to the game's desktop.jar"; exit 1; }
rm -rf build/classes && mkdir -p build/classes
javac --release 17 -Xlint:all,-serial,-processing -encoding UTF-8 -cp "$JAR" -d build/classes $(find src -name '*.java')
cp -r assets/. build/classes/
cp ../LICENSE build/classes/LICENSE
rm -f build/archipelago-mindustry.jar
(cd build/classes && jar cf ../archipelago-mindustry.jar .)
echo "built mod/build/archipelago-mindustry.jar"
