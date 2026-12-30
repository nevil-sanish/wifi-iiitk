# WiFi IIITK

Signs you in to the **IIIT Kottayam** Wi-Fi by itself, and again every time the session times out.
Made for both `IIITKottayam` and `IIITKottayam_5G`, on Android, Linux and Windows.

## Android (10 or newer)

1. Download **[wifi-iiitk.apk](https://github.com/nevil-sanish/wifi-iiitk/releases/latest/download/wifi-iiitk.apk)** and open it. Allow installing from your browser if asked.
2. Type your college Wi-Fi username and password, then tap **Save and sign in**.
3. Allow notifications, then tap **Allow** under "Allow background use".

## Linux

Needs NetworkManager and systemd (Ubuntu, Fedora, Arch, Mint and most others). No sudo.

```bash
curl -fsSL https://raw.githubusercontent.com/nevil-sanish/wifi-iiitk/main/linux/install.sh | bash
```

## Windows (10 or 11)

Open **PowerShell** (not as administrator) and paste:

```powershell
irm https://raw.githubusercontent.com/nevil-sanish/wifi-iiitk/main/windows/install.ps1 | iex
```

Both installers ask for your login once, then start by themselves every time you log in to the computer.

## Commands (Linux and Windows)

| Command | What it does |
|---|---|
| `wifi-iiitk login` | Save or change your college login |
| `wifi-iiitk status` | Show what is going on |
| `wifi-iiitk check` | Sign in now |
| `wifi-iiitk best` | Move to the strongest router (Linux only) |
| `wifi-iiitk log` | Recent activity |
| `wifi-iiitk on` / `off` | Start or stop automatic sign-in |
| `wifi-iiitk forget` | Delete the saved login |
| `wifi-iiitk uninstall` | Remove everything |

## How it works

- It signs in as soon as you join the Wi-Fi. Laptops then check about once a minute.
- To save battery, the phone reads the login page's own timer and sleeps until just before it runs out. It also reacts when the screen turns on or Android notices the login page.
- After 3 refused logins it stops, so your account is not hammered. Fix the login, or use **Sign in now** / `wifi-iiitk check`.
- **Speed:** it cannot raise the college's speed limit. On Linux it moves to a stronger router at start-up and after sleep. On Android it warns you about a weak signal or the slow 2.4 GHz band.

## Your password

- It stays on your device: encrypted on Android and Windows; on Linux in `~/.config/wifi-iiitk/login`, a plain file only your user can read.
- It is only sent over https, to a page with a valid `iiitkottayam.ac.in` certificate. Fake hotspots get nothing.
- There is no server and no tracking. To see if the internet works, it contacts `connectivitycheck.gstatic.com` (Android also `neverssl.com`). The Android speed test uses Cloudflare, only when you tap it.

## Build and test

```bash
bash tests/linux.sh                                        # Linux script, against a fake login page
cd android && ./gradlew testDebugUnitTest assembleRelease  # needs JDK 21 and the Android SDK
```

The Windows tests (`tests/windows.ps1`) run on GitHub, on a real Windows machine.

## Credits

Based on the idea and login steps of **[wired](https://github.com/Sanjay-Sunil/wired)** by
[Sanjay Sunil](https://github.com/Sanjay-Sunil), which does this for Linux. The code here is a new implementation.

Unofficial; not affiliated with IIIT Kottayam. Use your own login and follow the college's network policy.
