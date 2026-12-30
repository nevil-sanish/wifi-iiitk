#!/bin/bash
# Installs wifi-iiitk for the current user. No sudo.
set -e
RAW=https://raw.githubusercontent.com/nevil-sanish/wifi-iiitk/main/linux
BIN=$HOME/.local/bin
UNITS=$HOME/.config/systemd/user

[[ $EUID -ne 0 ]] || { echo "Run this as your normal user, without sudo."; exit 1; }
for tool in nmcli systemctl curl flock; do
  command -v "$tool" >/dev/null || { echo "wifi-iiitk needs '$tool' (NetworkManager, systemd, curl, util-linux)."; exit 1; }
done

here=$(cd "$(dirname "${BASH_SOURCE[0]:-/nonexistent/x}")" 2>/dev/null && pwd || true)
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
for file in wifi-iiitk wifi-iiitk.service; do
  if [[ -n $here && -f $here/wifi-iiitk && -f $here/wifi-iiitk.service ]]; then cp "$here/$file" "$work/$file"
  else curl -fsSL "$RAW/$file" -o "$work/$file"; fi
done
install -Dm755 "$work/wifi-iiitk" "$BIN/wifi-iiitk"
install -Dm644 "$work/wifi-iiitk.service" "$UNITS/wifi-iiitk.service"

systemctl --user daemon-reload
[[ -s ${XDG_CONFIG_HOME:-$HOME/.config}/wifi-iiitk/login ]] || "$BIN/wifi-iiitk" login || true
systemctl --user enable wifi-iiitk
systemctl --user restart wifi-iiitk
echo "wifi-iiitk is running. Try: wifi-iiitk status"
case ":$PATH:" in *":$BIN:"*) ;; *) echo "Note: add $BIN to your PATH to use the 'wifi-iiitk' command." ;; esac
