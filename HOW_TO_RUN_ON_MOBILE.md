# How to Run DualCreator Camera on Your Mobile (Without Installing Large SDKs)

You do **not** need to install Flutter SDK or Android Studio (several GB) on your PC to build the `.apk` and run it on your phone. You can compile the APK in the cloud for free using **GitHub Actions** (0 MB installed locally) and download it straight to your phone.

---

## Method 1: Build APK in the Cloud via GitHub Actions (Recommended — 0 MB on Your PC)

A ready-to-run workflow is already included at `.github/workflows/build-apk.yml`.

### Step 1: Push This Project to GitHub
Open PowerShell in `D:\V Personal\APPS\Dual_camera_app`:
```powershell
git init
git add .
git commit -m "Initial DualCreator Camera app"
git branch -M main
git remote add origin https://github.com/<YOUR_USERNAME>/<YOUR_REPO>.git
git push -u origin main
```
*(If you prefer not to use command line, you can also upload the folder via GitHub Desktop or github.com.)*

### Step 2: Download the Built APK
1. Open your repository on **github.com**.
2. Click the **Actions** tab at the top.
3. Click the **Build Android APK** workflow run (takes ~3–5 minutes).
4. Scroll down to **Artifacts** and download **`dual-creator-camera-apk`** (extract the `.zip` to get `app-release.apk`).
   - *Tip:* You can open github.com directly in your **phone's browser** and download the APK right onto your mobile!

### Step 3: Install & Run on Your Android Phone
1. Copy `app-release.apk` to your phone (or download it directly on your phone).
2. Tap `app-release.apk` in your phone's **Files** app.
3. If prompted, allow **"Install unknown apps"** for your browser / Files app, then tap **Install**.
4. Open **DualCreator Camera**, grant Camera, Microphone, Photos/Videos, and Notification permissions, and start recording!

---

## Method 2: Build Locally Only If You Want USB Debugging Later

If you later want to compile locally on your PC, note that `C:\` only has ~4.5 GB free while `D:\` has ~92 GB free (and **Java 17** is already installed):
1. Install **Flutter SDK** to `D:\Dev\flutter`.
2. Install **Android Command-line Tools** (without the heavy Android Studio IDE) to `D:\Dev\Android\Sdk` and set `ANDROID_HOME=D:\Dev\Android\Sdk` and `GRADLE_USER_HOME=D:\Dev\.gradle`.
3. Connect your phone with **USB Debugging** enabled and run:
   ```powershell
   flutter pub get
   flutter build apk --release
   flutter install --release
   ```

---

## On-Device Testing Checklist

1. **Simultaneous Preview:** Verify both rear (full screen) and front (floating PiP window) camera feeds are live. *(Requires Android 11+ and hardware concurrent camera support; unsupported devices gracefully fall back to single camera mode with a notice banner.)*
2. **Move & Resize PiP:** Drag the floating window anywhere, pinch or drag its bottom-right corner handle to resize, or tap it to swap Front ↔ Rear cameras.
3. **Split-Screen:** Switch between **PiP** and **Split** in the bottom bar.
4. **Pause / Resume & Audio:** Start recording, test **Pause** / **Resume**, mute/unmute mic, then **Stop**.
5. **Auto-Saved Gallery:** Confirm the **"Video saved successfully"** notification appears and the MP4 plays with synced audio inside **Creator Gallery** and your phone's Gallery under **`Movies/DualCreatorCamera/`**.
