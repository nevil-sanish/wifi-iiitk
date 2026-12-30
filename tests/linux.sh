#!/bin/bash
# Runs linux/wifi-iiitk against a fake login page. Uses temporary folders only.
cd "$(dirname "$0")/.." || exit 1
T=$(mktemp -d); SERVERS=()
trap 'kill "${SERVERS[@]}" 2>/dev/null; rm -rf "$T"' EXIT
bash tests/make_certs.sh "$T"
export XDG_CONFIG_HOME=$T/config XDG_RUNTIME_DIR=$T/run WIFI_IIITK_ANY_NETWORK=1 CURL_CA_BUNDLE=$T/ca.pem
mkdir -p "$T/config/wifi-iiitk" "$T/run"
bad=0

portal() {  # $1 = certificate to use
  mkdir -p "$T/$1"; echo normal >"$T/$1/mode"
  python3 tests/fake_portal.py "$T/$1.pem" "$T/$1.key" "$T/$1" >"$T/$1/ports" & SERVERS+=($!)
  for _ in $(seq 50); do [[ -s $T/$1/ports ]] && break; sleep 0.1; done
  STATE=$T/$1
  read -r http _ <"$STATE/ports"
  export WIFI_IIITK_PROBE=http://127.0.0.1:$http/generate_204
}
save() { printf '%s\n%s\n' student "$1" >"$T/config/wifi-iiitk/login"; }
reset() { rm -f "$STATE"/{online,posts,kept}; echo "${1:-normal}" >"$STATE/mode"; }
expect() {  # name, wanted text
  local out; out=$(linux/wifi-iiitk check 2>&1)
  if [[ $out == *"$2"* ]]; then echo "ok    $1"; else echo "FAIL  $1: got '$out'"; bad=1; fi
}
is() { if eval "$2"; then echo "ok    $1"; else echo "FAIL  $1"; bad=1; fi; }
GOOD=" p&ss=w%rd +é'\"\$x"

portal college
save "$GOOD"; reset
expect "signs in, with an awkward password" "Signed in."
expect "notices it is already online" "Online."
is "refreshes the session" '[[ -e $STATE/kept ]]'
rm "$STATE/online"; expect "signs in again after a timeout" "Signed in."
is "password only ever went over https" '! grep -qx http "$STATE/posts"'
save wrong; reset
expect "reports a refused login" "Login refused (1 of 3)"
reset http; save "$GOOD"
expect "refuses a login form without https" "not sent"
is "sent nothing to it" '[[ ! -e $STATE/posts ]]'
reset stranger
expect "refuses a login page on another site" "not sent"
is "sent nothing to it" '[[ ! -e $STATE/posts ]]'
reset other
expect "leaves other login pages alone" "different login page"
rm "$T/config/wifi-iiitk/login"; reset
expect "asks for a login when none is saved" "No login saved"

# The background service must stop by itself after three refusals.
save wrong; reset; rm -f "$T/run/wifi-iiitk/fails"
for _ in 1 2 3 4 5; do bash -c 'set -- ; . linux/wifi-iiitk >/dev/null; check'; done
is "stops after 3 refused logins" '[[ $(wc -l <"$STATE/posts") == 3 ]]'

portal impostor; save "$GOOD"; reset
expect "refuses a copycat certificate" "not sent"
is "sent nothing to it" '[[ ! -e $STATE/posts ]]'

# Picking a router, with a stand-in for nmcli.
mkdir "$T/bin"
cat >"$T/bin/nmcli" <<'N'
#!/bin/bash
on=$(cat "$FAKE/on")
row() { local a=no; [[ $2 == "$on" ]] && a=yes; if [[ $mode == short ]]; then echo "$a:$2"; else echo "$a:$1:$3 MHz:$2:IIITKottayam_5G"; fi; }
case "$*" in
  *DEVICE,TYPE,STATE*) echo "wlan0:wifi:connected:IIITKottayam_5G" ;;
  *"ACTIVE,BSSID dev"*) mode=short ;;&
  *"dev wifi list"*) row 92 'AA\:AA\:AA\:AA\:AA\:02' 2462; row 79 'AA\:AA\:AA\:AA\:AA\:05' 5180; row 60 'AA\:AA\:AA\:AA\:AA\:06' 5785 ;;
  *802-11-wireless.ssid*) echo IIITKottayam_5G ;;
  *NAME,TYPE*) echo "IIITKottayam_5G:802-11-wireless" ;;
  *"con up"*) [[ -e $FAKE/stuck ]] || sed 's/:/\\:/g' <<<"${*: -1}" >"$FAKE/on" ;;
esac
N
chmod +x "$T/bin/nmcli"
export FAKE=$T
pick() { echo "$1" >"$T/on"; PATH=$T/bin:$PATH linux/wifi-iiitk best 2>&1; }
is "leaves strong 2.4 GHz for good 5 GHz" '[[ $(pick "AA\:AA\:AA\:AA\:AA\:02") == Moved* && $(<"$T/on") == *05 ]]'
is "stays on the best 5 GHz router" '[[ $(pick "AA\:AA\:AA\:AA\:AA\:05") == Already* ]]'
touch "$T/stuck"
is "does not claim a move that did not happen" '[[ $(pick "AA\:AA\:AA\:AA\:AA\:02") == "Could not"* ]]'
exit $bad
