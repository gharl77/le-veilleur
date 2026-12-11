<p align="center"><img src="docs/images/logo.svg" width="112" alt="Le Veilleur logo"></p>

<h1 align="center">Le Veilleur</h1>

<p align="center">
A bedside clock for the Amazon Echo Show 5 running LineageOS, with alarms and Home Assistant buttons.<br>
<b>English</b> · <a href="README.fr.md">Français</a>
</p>

<p align="center"><img src="docs/images/clock-en.png" width="600" alt="Le Veilleur on an Echo Show 5"></p>

## Features

- **Full-screen clock** with five styles: digital, thin, analog, segments and words. You can pick the color, 12/24-hour format, seconds and date.
- **Next alarm** in the top-right corner, shown only when an alarm is set.
- **Alarms** with repeat days, snooze, gradual volume and automatic stop. Set them on the device or from any browser.
- **Home Assistant**: room temperature and humidity in a corner. Touch the screen to show up to 4 buttons for lights and physical switches.
- **Screen brightness**, with a night mode that lowers it during a time range.
- **Web settings** reachable by name on your network: `http://veilleur.local:8080`.
- **Updates** checked automatically on GitHub, installed from the web page or the device.
- **French and English**: automatic by default, or chosen in the settings.

## Requirements

- An **Echo Show 5 (1st generation)** running **LineageOS 18.1** (Android 11). Le Veilleur also runs on any Android 9 or later device, but it is designed for the 960 × 480 screen of the Echo Show 5.
- A computer with **adb** ([Android platform tools](https://developer.android.com/tools/releases/platform-tools)) for the first installation.
- Optional: a **Home Assistant** server on the same network.

## Installation

1. Download `le-veilleur-<version>.apk` from the [latest release](https://github.com/gharl77/le-veilleur/releases/latest).
2. Connect the Echo Show with USB debugging enabled, then install:
   ```bash
   adb install le-veilleur-2026.12.1.apk
   ```
3. Make Le Veilleur the home screen, so it is always shown and comes back after a restart:
   ```bash
   adb shell cmd package set-home-activity io.github.gharl77.leveilleur/.ClockActivity
   ```
   You can also press the Home button on the device, choose **Le Veilleur**, then **Always**.
4. Touch the screen. The web settings address is shown at the bottom left.

## Using Le Veilleur

### On the device

Touch the screen to open the panel:

- the **☀ slider** at the top sets the brightness. It changes the day brightness, or the night brightness while night mode is active;
- the **Home Assistant buttons** turn your lights and switches on or off;
- **Alarms** and **Settings** open the settings on the device;
- the web settings address is shown at the bottom left.

The panel hides itself after a few seconds (10 by default).

When an alarm rings, tap **Snooze** or **Stop**. The volume rises gradually, and the alarm stops by itself after 10 minutes by default.

### Web settings

Open `http://veilleur.local:8080` from a computer or phone on the same network. If `.local` names do not work on your device (some Android phones), use the IP address shown on the clock.

<p align="center"><img src="docs/images/web-en.png" width="560" alt="Web settings"></p>

The page is split into five sections:

| Section | What you set |
|---|---|
| **Display** | Clock style and color, 24-hour format, seconds, date, brightness and night mode |
| **Alarms** | Add, enable, label and repeat alarms; volume, snooze length, automatic stop; ring test |
| **Home Assistant** | Address, token, temperature and humidity sensors, the 4 buttons |
| **Device** | Language, network name, web interface password |
| **Updates** | Installed and latest version, check, install, automatic checks |

Remember to click **Save** at the bottom of the page.

### Home Assistant

1. In Home Assistant, open your **profile → Security → Long-lived access tokens** and create a token. An admin account is not required.
2. In the **Home Assistant** section, enter the address (for example `http://192.168.1.10:8123`), paste the token, then click **Test connection**.
3. Choose the temperature and humidity sensors. Type a few words to search by name or `entity_id`.
4. Choose up to 4 buttons. Only **lights** and **physical switches or plugs** are offered. Switches without a device, configuration entities and hidden entities are left out. You can set a label and an icon for each button.

The token is stored on the device only, and is never shown again in the page. If you change the Home Assistant address, you must enter the token again.

### Network name

In **Device**, the network name (`veilleur` by default) gives the address `http://<name>.local:8080`. Use letters, digits and hyphens. Give each Echo Show its own name if you have several.

### Web interface password

By default, anyone on your network can open the settings. In **Device → Web interface security**, set a password; browsers will ask for it (any user name works). Settings opened on the device itself do not need it.

## Updates

Le Veilleur checks GitHub for a new version every 6 hours (you can turn this off). When an update is available, the panel on the device shows it, and the **Updates** section offers an **Update** button.

You can start the update from the web page or from the settings on the device:

1. The first time, Android opens **Install unknown apps**. Turn on **Allow from this source** for Le Veilleur, go back, then start the update again.
2. Le Veilleur downloads the new version and checks it is signed by the same key.
3. **Android asks for a confirmation on the device screen**: tap **Install**. Android does not allow an app to update itself without this confirmation.

After the update, Android shows its own launcher; press Home to get back to the clock. To have Le Veilleur come back by itself, click **Allow on the device** in the **Updates** section, choose **Le Veilleur** in the list, and turn on **Allow display over other apps**. This is optional.

Your settings are kept during updates.

### Version numbers

Versions follow `year.month.n`: `2026.12.1` is the first version published in December 2026, and `2026.12.2` the second one. The Android version code is `year × 10000 + month × 100 + n`, for example 20261201.

## Building from source

You need JDK 17 and the Android SDK (platform 35).

```bash
git clone https://github.com/gharl77/le-veilleur.git
cd le-veilleur
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/`.

To sign with your own key, create a `keystore.properties` file at the root of the project. It is ignored by git.

```properties
storeFile=/path/to/my-key.jks
storePassword=…
keyAlias=…
keyPassword=…
```

Without this file, the build is signed with the debug key. Android only installs an update signed with the same key as the installed app. A build signed with your own key cannot update an official release, and the reverse is also true; uninstall first to switch.

### Publishing a version

1. Change `appVersion` in `app/build.gradle.kts`, for example `2027.1.1`.
2. Build, then publish the APK in a GitHub release tagged `v2027.1.1`:
   ```bash
   ./gradlew assembleRelease
   cp app/build/outputs/apk/release/le-veilleur-2027.1.1-release.apk le-veilleur-2027.1.1.apk
   gh release create v2027.1.1 le-veilleur-2027.1.1.apk --title "Le Veilleur 2027.1.1" --notes-file notes.md
   ```

## Uninstalling

```bash
adb uninstall io.github.gharl77.leveilleur
```

## Network and privacy

- The web settings use port **8080** (plain HTTP on your local network). The `.local` name is answered on port **5353** (mDNS).
- Le Veilleur only connects to your Home Assistant server and to `api.github.com` and `github.com` for updates.
- No data is sent anywhere else.

## License

[MIT](LICENSE)
