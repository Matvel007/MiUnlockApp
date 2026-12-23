<div align="center">

# MiUnlockApp

**A companion for applying to unlock a Xiaomi bootloader and for unlocking it straight from a phone.**

[![Русский](https://img.shields.io/badge/README-%D0%A0%D1%83%D1%81%D1%81%D0%BA%D0%B8%D0%B9-ff6900)](README_RU.md)
[![Українська](https://img.shields.io/badge/README-%D0%A3%D0%BA%D1%80%D0%B0%D1%97%D0%BD%D1%81%D1%8C%D0%BA%D0%B0-ff6900)](README_UK.md)
[![简体中文](https://img.shields.io/badge/README-%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87-ff6900)](README_ZH.md)
[![Version](https://img.shields.io/badge/version-1.6-ff6900)](https://github.com/Matvel007/MiUnlockApp/releases)

</div>

> [!IMPORTANT]
> MiUnlockApp is an independent app and is not affiliated with Xiaomi. It helps prepare and send the standard application, but Xiaomi decides whether to grant access.
>
> **Translation note:** the English interface and this English README are **machine-translated** and may contain inaccuracies.

## Screenshots

<div align="center">
  <img src="Screenshots/Mode%20selection.png" width="160" alt="Mode selection">
  <img src="Screenshots/Bootloader%20unlock.png" width="160" alt="Bootloader unlock">
  <img src="Screenshots/Application%20screen.jpg" width="160" alt="Application screen">
  <img src="Screenshots/settings.jpg" width="160" alt="Settings screen">
</div>

## What It Does

Two independent modes: **unlock application** and **bootloader unlock**.

Unlock mode:

- Works like a PC: the target phone is connected to this phone over an OTG cable in fastboot.
- Its own Mi Account session, separate from the application mode.
- Reads the device token, checks the data wipe, gets the Xiaomi signature and hands it to the bootloader.
- Asks for confirmation before the irreversible step and logs every stage.
- Clear status: how many hours are left to wait or which step it stopped at.

Application mode:

- Sign in with a Xiaomi Account directly in the app; QR sign-in for the request mode, code sign-in for the unlock mode.
- Check whether the account is ready for an unlock application.
- Advance mode: **Auto** measures RTT on Start and refreshes before midnight; **Manual** uses the slider value.
- Two calculation formulas to choose from: **Old** — the previous working algorithm, with a caveat (may submit before midnight Beijing time); **New** — more precise, arrives after midnight.
- Connection warm-up before sending: main and backup connections to Xiaomi are opened in advance, so at the right moment the request goes out without DNS/TCP/TLS delay.
- Clock check against Xiaomi servers, not the local time: before sending, the time is refined using Xiaomi's `Date` header; the phone clock is only a fallback if the network is unavailable.
- Wait for the right time and send the application automatically.
- Optionally route Xiaomi Account sign-in, API checks, and the application request through an HTTP proxy.
- Stay active in the background with the screen off.
- Show a live status in notifications, including a stop button.
- Detailed log of every step with a “Copy full log” button — if something fails, the whole log is one tap away.
- Switch between Russian, English, Ukrainian and Chinese in the settings of either mode.
- Updated interface with a layout that adapts to large screens.
- Keep account details on the device only.
- Run on both 64-bit (arm64-v8a) and 32-bit (armeabi-v7a) ARM devices, as well as x86_64 (Chromebooks, emulators).

## Install

1. Download the latest APK from **Releases**.
2. Allow installation from the app you used to download the file.
3. Install and open MiUnlockApp.

## Compatibility

- Android 8.0 (API 26) or newer.
- ARM processors: **arm64-v8a** (ARMv8, 64-bit) and **armeabi-v7a** (ARMv7, 32-bit).
- **x86_64** processors (64-bit): Chromebooks (ARCVM), Intel/AMD devices and emulators (32-bit x86 is not supported).
- Unlock mode needs USB host (OTG): the target phone is connected to this phone.

### USB inside Waydroid (x86_64)

The Waydroid container does not see USB devices until they are passed through. To let unlock mode (fastboot) see a connected phone:

1. Declare USB host inside Android:

```sh
sudo mkdir -p /var/lib/waydroid/host-permissions /var/lib/waydroid/overlay/vendor/etc/permissions
printf '%s\n' \
  '<?xml version="1.0" encoding="utf-8"?>' \
  '<permissions>' \
  '    <feature name="android.hardware.usb.host" />' \
  '</permissions>' \
  | sudo tee /var/lib/waydroid/host-permissions/android.hardware.usb.host.xml \
               /var/lib/waydroid/overlay/vendor/etc/permissions/android.hardware.usb.host.xml >/dev/null
```

2. Bind the USB nodes into the LXC container:

```sh
grep -q '/dev/bus/usb' /var/lib/waydroid/lxc/waydroid/config_nodes ||
  echo 'lxc.mount.entry = /dev/bus/usb dev/bus/usb none rbind,create=dir,optional 0 0' \
    | sudo tee -a /var/lib/waydroid/lxc/waydroid/config_nodes >/dev/null
```

3. Allow fastboot devices (Google 18d1, Xiaomi 2717, Qualcomm 05c6, MediaTek 0e8d):

```sh
printf '%s\n' \
  'SUBSYSTEM=="usb", ATTR{idVendor}=="18d1", MODE="0666"' \
  'SUBSYSTEM=="usb", ATTR{idVendor}=="2717", MODE="0666"' \
  'SUBSYSTEM=="usb", ATTR{idVendor}=="05c6", MODE="0666"' \
  'SUBSYSTEM=="usb", ATTR{idVendor}=="0e8d", MODE="0666"' \
  | sudo tee /etc/udev/rules.d/51-android-fastboot.rules >/dev/null
sudo udevadm control --reload-rules && sudo udevadm trigger --subsystem-match=usb
```

4. Restart Waydroid:

```sh
waydroid session stop
sudo systemctl restart waydroid-container
```

On Chromebook (ARCVM) USB passthrough is handled by ChromeOS itself and depends on the ChromeOS version and model — this has not been tested; the recipe above is for Waydroid on a regular Linux laptop.

## What The Firmware May Warn About

The app is not distributed through an app store, so MIUI, HyperOS and realme may show warnings. All of them are about installing and background work, not about your data.

- **"App could not be verified" or "risky app".** That is the built-in firmware scanner reacting to a self-signed APK. Install anyway.
- **"App built for an older version of Android".** Shows up on new firmware, does not block the install.
- **Autostart.** Off by default: without permission a submitted request will not continue after a phone reboot.
- **Battery saver.** The firmware may stop background work — then waiting and sending the request never finish.
- **Notifications.** On Android 13 and newer the permission is asked separately; without it the progress is invisible.
- **OTG.** On MIUI the OTG switch turns itself off after about 10 minutes — without it the target phone is not detected.
- **USB access.** When the target phone is connected, the system asks for permission to access the USB device.

## How To Use

The app opens with the mode selection screen.

### Bootloader unlock

1. Pick **Bootloader unlock**.
2. Sign in to Mi Account — this is a separate session.
3. Make sure the application is approved (the **Unlock application** mode shows
   that the account has permission). **Binding works only after approval**: the
   phone will not accept it before that.
4. On the target phone, sign in to the **same** account and link it:
   Settings → Additional settings → Developer options →
   **Mi Unlock status** → “Add account and device”.
5. Linking starts a mandatory waiting period on Xiaomi's side. While it runs,
   **do not add the account on the phone again** — the countdown restarts from
   scratch. The app shows how many hours are left.
6. Put the target phone into fastboot (power off, then hold Volume Down and Power).
7. Connect it to this phone with an OTG cable. **Do this before starting the
   unlock**: a device connected in advance is detected more reliably.
8. Tap **Find device** and allow USB access.
9. Tap **Unlock** and confirm the data wipe.

The account must be linked on the very phone you are unlocking: the
account-and-device pair is unique, so a link made on another phone does not count.

### Unlock application

1. Open **Settings** and tap **Enable notifications**.
2. Tap **Disable battery optimization** and allow it.
3. On Xiaomi phones, also allow Autostart and set battery use to **No restrictions**.
4. Return to the main screen and sign in to your Xiaomi Account.
5. Tap **Check** to see the account status; in Auto mode it also shows a preview of the advance.
6. In **Precise start**, choose **Auto** or **Manual** and the **Old** / **New** formula. Auto recalculates the advance on Start and again before midnight; Manual uses the slider value.
7. Optionally configure and test an HTTP proxy in **Settings** before the check.
8. Tap **Start** when the account is ready.
9. The app keeps working in the background. The notification shows its current status and lets you stop it at any time.

Advance formulas:

- **Old** — the previous algorithm (`RTT / 2 + spread + margin`). Kept as a working option, but it may submit before midnight Beijing time.
- **New** — fastest RTT (`fastest RTT / 2 − margin`). More precise on a fast connection: the application arrives after midnight Beijing time.

## Important

- Use the app only with your own Xiaomi Account.
- Keep your phone connected to the internet while it is waiting.
- Do not close the app from the recent-apps screen while it is working.
- The final decision and any waiting period are controlled by Xiaomi.
- In unlock mode, do not unplug the OTG cable before the operation finishes: the
  bootloader must receive the signature and the command back to back.
- Unlocking erases everything on the target phone. Back it up beforehand.

## Privacy

- Your password and one-time verification code are used only while you sign in and are not saved.
- The app keeps the session needed for the application on your device.
- If configured, proxy address and credentials are kept locally on the device to use the chosen proxy for Xiaomi API requests.
- Without a configured proxy, account details are sent only to Xiaomi. A proxy provider can observe connection metadata; use only a proxy you trust.

## Community

Questions, test builds and feedback live in the [4PDA thread](https://4pda.to/forum/index.php?showtopic=1124335). The app has a 4PDA button in the header that opens it.

## License

This project is available under the [MIT License](LICENSE).

<div align="center">

Made for Android with ChatGPT 5.6 Terra and DeepSeek-V4.1 Flash ❤️

</div>
