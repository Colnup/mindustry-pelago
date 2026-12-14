# Mindustry Archipelago: build, generate a test multiworld, host it and play it with the Steam copy of the game.
#
#   just play            build everything, generate from testing/players, start a local server, launch the game
#                        connected to it, and stop the server when the game closes
#   just play erekir     same, with one of the other player files (testing/players-<name>/)
#
# The game runs with its own data folder (testing/run/saves), never your normal saves.
# Environment overrides: MINDUSTRY_STEAM_DIR, MINDUSTRY_JAR (e.g. a non-Steam Mindustry.jar), ARCHIPELAGO_DIR,
# AP_PORT, MINDUSTRY_JVM_ARGS (extra JVM arguments for the game).

set shell := ["bash", "-euo", "pipefail", "-c"]

root := justfile_directory()
steam_game := env_var_or_default("MINDUSTRY_STEAM_DIR", env_var("HOME") / ".local/share/Steam/steamapps/common/Mindustry")
# The game jar to run. Defaults to the Steam copy; point it at a non-Steam Mindustry.jar to run without Steam.
game_jar := env_var_or_default("MINDUSTRY_JAR", steam_game / "jre/desktop.jar")
java := steam_game / "jre/bin/java"
archipelago := env_var_or_default("ARCHIPELAGO_DIR", "/opt/Archipelago")
port := env_var_or_default("AP_PORT", "38281")
steam_app_id := "1127400"

testing := root / "testing"
run_dir := testing / "run"
# The Steam build ignores MINDUSTRY_DATA_DIR once steam_appid.txt is in its working directory and uses ./saves there;
# the non-Steam jar is pointed at the same folder through MINDUSTRY_DATA_DIR.
data_dir := run_dir / "saves"
output_dir := testing / "output"

# List the recipes
default:
    @just --list

# Build the mod jar and the apworld into dist/
build: mod apworld

# Compile the mod against the game jar
mod:
    MINDUSTRY_JAR="{{game_jar}}" "{{root}}/mod/build.sh"
    mkdir -p "{{root}}/dist"
    cp "{{root}}/mod/build/archipelago-mindustry.jar" "{{root}}/dist/"

# Package dist/mindustry.apworld
apworld:
    python3 "{{root}}/tools/build_apworld.py"

# Re-extract game data from the game jar (only needed after a game update)
data:
    #!/usr/bin/env bash
    set -euo pipefail
    work="$(mktemp -d)"
    trap 'rm -rf "$work"' EXIT
    javac -d "$work" -cp "{{game_jar}}" "{{root}}/tools/dump/DumpGameData.java"
    java -cp "{{game_jar}}:$work" DumpGameData "{{game_jar}}" "{{root}}/tools/game_dump.json"
    python3 "{{root}}/tools/gen_data.py" "{{root}}/tools/game_dump.json" "{{game_jar}}"

# Redraw the mod's sprites (needs Pillow)
sprites:
    python3 "{{root}}/tools/make_sprites.py"

# Install the apworld into the Archipelago install's custom_worlds
install-apworld: apworld
    cp "{{root}}/dist/mindustry.apworld" "{{archipelago}}/custom_worlds/mindustry.apworld"
    @echo "installed into {{archipelago}}/custom_worlds"

# Generate a multiworld from testing/players (or testing/players-<set>) into testing/output
generate set="": install-apworld
    #!/usr/bin/env bash
    set -euo pipefail
    players="{{testing}}/players{{ if set == "" { "" } else { "-" + set } }}"
    [ -d "$players" ] || { echo "no player files in $players"; exit 1; }
    mkdir -p "{{output_dir}}"
    rm -f "{{output_dir}}"/AP_*.zip
    cd "{{archipelago}}"
    ./ArchipelagoGenerate --player_files_path "$players" --outputpath "{{output_dir}}" </dev/null
    ls "{{output_dir}}"/AP_*.zip

# Host the newest generated multiworld on localhost (Ctrl+C to stop)
serve:
    #!/usr/bin/env bash
    set -euo pipefail
    zip="$(ls -t "{{output_dir}}"/AP_*.zip 2>/dev/null | head -1)"
    [ -n "$zip" ] || { echo "nothing generated yet; run: just generate"; exit 1; }
    cd "{{archipelago}}"
    exec ./ArchipelagoServer --host 127.0.0.1 --port {{port}} "$zip"

# Launch Mindustry with the mod and the test data folder; slot="" leaves the connect form empty
launch slot="": mod
    #!/usr/bin/env bash
    set -euo pipefail
    mkdir -p "{{data_dir}}/mods"
    # only the fresh build: an older copy (jar or zip) next to it would load as the same mod
    rm -f "{{data_dir}}"/mods/archipelago-mindustry.*
    cp "{{root}}/mod/build/archipelago-mindustry.jar" "{{data_dir}}/mods/"
    # The Steam build restarts itself through Steam (with the normal saves folder) unless it finds
    # steam_appid.txt in its working directory; with it, the game runs here with our data folder.
    echo "{{steam_app_id}}" > "{{run_dir}}/steam_appid.txt"
    cd "{{run_dir}}"
    connect=()
    [ -z "{{slot}}" ] || connect=("-Darchipelago.connect=localhost:{{port}}/{{slot}}")
    SteamAppId={{steam_app_id}} SteamGameId={{steam_app_id}} MINDUSTRY_DATA_DIR="{{data_dir}}" \
        "{{java}}" -XX:+ShowCodeDetailsInExceptionMessages -XX:+UseCompactObjectHeaders --enable-native-access=ALL-UNNAMED \
        "${connect[@]}" ${MINDUSTRY_JVM_ARGS:-} -jar "{{game_jar}}"

# The whole loop: build, generate, host, play as the first player file's slot; the server stops with the game
play set="": (generate set) mod
    #!/usr/bin/env bash
    set -euo pipefail
    players="{{testing}}/players{{ if set == "" { "" } else { "-" + set } }}"
    slot="$(grep -h -m1 '^name:' "$players"/*.yaml | head -1 | sed 's/^name:[[:space:]]*//; s/[[:space:]]*$//')"
    if (exec 3<>/dev/tcp/127.0.0.1/{{port}}) 2>/dev/null; then
        echo "port {{port}} is already in use; stop that server or set AP_PORT"; exit 1
    fi
    mkdir -p "{{testing}}"
    just --justfile "{{justfile()}}" serve > "{{testing}}/server.log" 2>&1 &
    server=$!
    trap 'kill $server 2>/dev/null; pkill -f "ArchipelagoServer --host 127.0.0.1 --port {{port}}" 2>/dev/null || true' EXIT
    for _ in $(seq 60); do
        (exec 3<>/dev/tcp/127.0.0.1/{{port}}) 2>/dev/null && break
        kill -0 $server 2>/dev/null || { cat "{{testing}}/server.log"; exit 1; }
        sleep 0.5
    done
    echo "server on localhost:{{port}} (log: testing/server.log); playing as $slot"
    just --justfile "{{justfile()}}" launch "$slot"

# Forget the test game's data (unlocks, saves, settings) so the next launch starts fresh
reset:
    rm -rf "{{run_dir}}" "{{testing}}/data" "{{output_dir}}" "{{testing}}/server.log"

# Run the apworld tests in an Archipelago source checkout
test archipelago_source:
    "{{root}}/tools/run_ap_tests.sh" "{{archipelago_source}}"
