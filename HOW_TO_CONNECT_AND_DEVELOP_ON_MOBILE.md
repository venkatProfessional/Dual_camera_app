# Connect Your Mobile, Test Live, and Develop Without Installing Large SDKs

This guide shows you how to **connect your Android phone to your PC, mirror its screen on your monitor, install builds, view live crash logs, and test while developing**—without installing Android Studio or the Flutter SDK (~5–10 GB).

The total footprint on your PC for this workflow is **~5 MB** (just a portable `.zip` of `scrcpy`, which also includes `adb`).

---

## 1. One-Time Setup (~5 MB Total, No Installer)

1. **Download `scrcpy` (includes `adb.exe`):**
   - Go to: https://github.com/Genymobile/scrcpy/releases
   - Download **`scrcpy-win64-v*.zip`** (~5 MB).
   - Extract it to `D:\Tools\scrcpy\` (0 bytes used on `C:\`, no installer needed).
2. **Prepare Your Android Phone:**
   - Open **Settings → About phone** and tap **Build number** 7 times to enable Developer Options.
   - Open **Settings → System → Developer options** (or **Additional settings → Developer options**).
   - Turn ON **USB debugging**.
3. **Connect Your Phone to Your PC:**
   - Plug in a **USB data cable** (not charge-only).
   - On your phone, tap **Allow** on the *"Allow USB debugging?"* popup (check *"Always allow from this computer"*).

---

## 2. See & Control Your Phone Live on Your PC Screen

Open PowerShell in `D:\Tools\scrcpy\` and run:

```powershell
.\adb.exe devices
.\scrcpy.exe
```

- `.\adb.exe devices` should show `<device_id>    device`.
- `.\scrcpy.exe` opens a live, low-latency window of your real phone screen right on your PC—you can click, drag the PiP window, rotate, and watch your dual-camera tests on your monitor while developing!

> **Tip (Wireless Mirroring after first USB plug-in):**
> ```powershell
> .\adb.exe tcpip 5555
> # Unplug USB, check your phone's Wi-Fi IP in Settings -> About phone -> IP address
> .\adb.exe connect <PHONE_IP>:5555
> .\scrcpy.exe
> ```

---

## 3. Fast Code → Build → Install → Test Loop (0 MB SDKs on PC)

Because Flutter SDK and Android SDK are not installed locally, **GitHub Actions** ([build-apk.yml](file:///D:/V%20Personal/APPS/Dual_camera_app/.github/workflows/build-apk.yml)) compiles the app for you in the cloud whenever you push:

1. **Edit code** in `D:\V Personal\APPS\Dual_camera_app` (Dart UI in `lib/` or Kotlin camera engine in `android/`).
2. **Push to GitHub:**
   ```powershell
   git add .
   git commit -m "Update dual camera feature"
   git push
   ```
3. **Download the APK from GitHub:**
   - Open your repo → **Actions** tab → latest **Build Android APK** run → **Artifacts** → download **`dual-creator-camera-apk`** and unzip `app-release.apk` (e.g. to `D:\Downloads\app-release.apk`).
4. **Install & Launch onto Your Connected Phone in 1 Command:**
   ```powershell
   D:\Tools\scrcpy\adb.exe install -r "D:\Downloads\app-release.apk"
   D:\Tools\scrcpy\adb.exe shell monkey -p com.dualcreator.camera -c android.intent.category.LAUNCHER 1
   ```
   *(`-r` updates the app in place without losing permissions or saved gallery videos.)*

---

## 4. Watch Live App Logs & Debug Errors While Testing

While running the app in `scrcpy`, open a second PowerShell window to watch live Flutter + Kotlin camera/MediaCodec logs in real time:

```powershell
D:\Tools\scrcpy\adb.exe logcat -c
D:\Tools\scrcpy\adb.exe logcat *:E flutter:V DualCamGlThread:V DualCamCameraThread:V
```

- If a camera error, permission issue, or encoder error ever happens on your hardware, the exact stack trace prints right in PowerShell.
- To pull a recorded test video from your phone onto your PC to inspect it:
  ```powershell
  D:\Tools\scrcpy\adb.exe shell ls /sdcard/Movies/DualCreatorCamera
  D:\Tools\scrcpy\adb.exe pull /sdcard/Movies/DualCreatorCamera/DualCreator_XXXX.mp4 D:\
  ```

---

## 5. What If You Want Instant UI Hot Reload Later?

- **Cloud Build (above):** Best when you want **0 MB** of Flutter/Android SDKs on your PC (takes ~3–4 min per cloud build).
- **Minimal CLI-Only Local Setup (no Android Studio IDE):** If you later decide you want 1-second Flutter Hot Reload over USB without installing Android Studio (~4–6 GB), installing only the Flutter `.zip` + Android `commandlinetools` (`platform-tools`, `platforms;android-35`, `build-tools;35.0.0`) onto **`D:\Dev`** takes ~2 GB on `D:\` and 0 bytes on `C:\`.
