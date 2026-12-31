#!/usr/bin/env bash
# Build before entering the isolated network. Never enable offline mode on the input server.
set -euo pipefail
if [[ $# != 2 && ( $# != 3 || ! "${3:-}" =~ ^--(fire|automation|carts|player-3d)$ ) ]]; then
  echo "Usage: bash $0 <stock Endstone server directory> <GP3D wheel> [--fire|--automation|--carts|--player-3d]" >&2
  exit 2
fi

base=$(realpath "$1")
wheel=$(realpath "$2")
fixture=$(cd "$(dirname "$0")" && pwd)
suite=smoke.py
if [[ ${3:-} == --fire ]]; then suite=fire.py; fi
if [[ ${3:-} == --automation ]]; then suite=automation.py; fi
if [[ ${3:-} == --carts ]]; then suite=carts.py; fi
if [[ ${3:-} == --player-3d ]]; then suite=volumes.py; fi
grep -qx '26.71' "$base/version.txt"
[[ "$wheel" == */endstone_griefprevention3d-*.whl ]]

# Keep the virtualenv path intact. Resolving its python symlink loses the
# environment, and relative paths stop working after we enter the test copy.
repo=$(cd "$fixture/../../../.." && pwd)
interpreters=("$repo/platforms/endstone/build/venv/bin/python" "$repo/build/legacy-lab/endstone/venv/bin/python" python3)
if [[ -n ${PYTHON:-} ]]; then interpreters=("$PYTHON"); fi
for candidate in "${interpreters[@]}"; do
  if python=$("$candidate" -B -c 'import sys, endstone, pip; print(sys.executable)' 2>/dev/null); then
    break
  fi
  python=
done
if [[ -z $python ]]; then
  echo "No usable Python with Endstone and pip. Tried ${interpreters[*]}." >&2
  echo 'Set PYTHON to the Python executable in your Endstone virtual environment.' >&2
  exit 1
fi
echo "Endstone Python $python"
out=$(mktemp -d "${TMPDIR:-/tmp}/gp3d-bedrock.XXXXXXXX")
echo "Evidence directory $out"
(cd "$fixture" && go build -mod=readonly -o "$out/probe" .)
cd "$out"
mkdir -p server/plugins
cp -R --reflink=auto "$base"/{bedrock_server,behavior_packs,config,data,definitions,resource_packs,version.txt,profanity_filter.wlist,packetlimitconfig.json} server/
cp "$wheel" server/plugins/
sha256sum server/bedrock_server server/plugins/*.whl probe | tee checksums.txt
printf '[]\n' > server/allowlist.json
printf '[]\n' > server/permissions.json
cat > server/endstone.toml <<'EOF'
[settings]
connection-throttle = 0
[network]
stun-servers = []
EOF
cat > server/server.properties <<'EOF'
server-ip=127.0.0.1
server-public-ip=192.0.2.1
server-port=19132
enable-lan-visibility=false
online-mode=false
allow-list=false
allow-cheats=true
gamemode=survival
difficulty=peaceful
level-name=Bedrock level
level-seed=555
level-type=FLAT
max-threads=2
view-distance=5
tick-distance=4
EOF

# NetherNet's ICE negotiation needs a non-loopback candidate. The clients and the
# server share only this dummy interface and loopback, with no route off the host.
unshare --user --map-root-user --net --pid --fork --kill-child bash -ec '
  ip link set lo up
  ip link add local0 type dummy
  ip addr add 192.0.2.1/24 dev local0
  ip link set local0 up
  export GP3D_ENDSTONE_OFFLINE_TEST=1 PIP_NO_INDEX=1
  exec "$@"
' fixture "$python" -B -u "$fixture/$suite" server 2>&1 | tee test.log
# Offline players have no XUID. Bedrock reports this exact persistence diagnostic
# once per op/deop while still changing the connected player's live privileges.
if ! awk -v note="Missing id, won't persist permissions on disk." '
  /^Server > (op|deop) TestStaff$/ { changing = 1 }
  /^Server \[[0-9:]+ INFO\]: (Opped|De-opped): TestStaff$/ { changing = 0 }
  changing && /^Server \[[0-9:]+ ERROR\]: / && substr($0, index($0, "]: ") + 3) == note {
    changing = 0
    next
  }
  /ERROR\]|Traceback|Exception/ { print; failed = 1 }
  END { exit failed }
' test.log; then
  echo 'Unexpected runtime error in server log' >&2
  exit 1
fi
