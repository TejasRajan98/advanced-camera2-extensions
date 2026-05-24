# Advanced Android Camera2 Extensions App (Pixel 8 Calibrated)

A premium, high-performance Android camera application utilizing the **Camera2 Extensions API** to unlock real-time, hardware-level image processing. This project is highly optimized for modern devices (calibrated on the **Google Pixel 8** running **Android 16 / API 36**) and integrates custom layout engines, visual HUDs, and stabilization pipelines.

---

## 🌟 Key Premium Features

### 📐 1. Perfect Viewfinder Aspect Ratio Matching & Matte Letterboxing
* **Geometric Accuracy**: Viewfinder stretching is eliminated. Circular and square objects maintain perfect proportions in the live feed.
* **Aspect Ratio Locking**:
  * **PHOTO Mode**: Viewfinder locks to a perfect **4:3 aspect ratio** ($3:4$ in portrait).
  * **VIDEO Mode**: Viewfinder locks to a perfect **16:9 aspect ratio** ($9:16$ in portrait).
* **Professional Matte Frame**: Wrapped inside a sleek, dark layout containing clean letterbox/pillarbox black bars (similar to standard professional mirrorless cameras), ensuring that **what you see in the viewfinder matches the captured files perfectly**.
* **Dynamic Sizing Sizing Queries**: On startup or mode transitions, the app queries your camera's physical capture capabilities to align preview sizes (e.g. `1440x1080` for stills, `1920x1080` for video) with robust, crash-proof fallbacks.

### 🎯 2. Calibrated Tap-to-Focus Coordinate Mapping
* **Normalized Touch Math**: Resolves focus coordinate skewing by dynamically calculating touch metering points against the **actual laid-out physical bounds of the `TextureView`** (`textureView.width`/`textureView.height`) rather than raw camera stream formats.
* Maps screen-touch coordinates with $100\%$ precision to the camera's sensor active array, guaranteeing instant autofocus lock exactly where your finger taps.

### 🍃 3. Real-Time Video Stabilization & Dynamic Control
* **Dual Stabilization Engine**: Automatically detects and activates **Optical Image Stabilization (OIS)** and **Electronic Video Stabilization (EIS)** based on your hardware capabilities.
* **Preview Stabilization**: Prefers modern API 33+ preview stabilization to keep both your live viewfinder feed and saved recorded output incredibly smooth.
* **Interactive Live Pill Toggle**: An emerald-green status badge (`🍃 STABILIZED`) floats at the top. Tapping it instantly swaps hardware parameters to disable stabilization (`🍃 STABILIZATION: OFF`) for artistic or diagnostic raw camera testing.
* **Diagnostics Dashboard**: Swipe up to reveal a fully populated telemetry dashboard with a modern HSL-styled Compose switch for real-time control.

### 👆 4. Retro-Mirrorless Gestures & HUD Visuals
* **Tap-to-Focus Ring**: Renders a stunning neon-amber (`#xFFFFCC00`) focus indicator overlay with retro brackets. Uses **spring physics** to animate onto the screen (scaling elasticly from `2.0x` to `1.0x`), holds steady, and fades out cleanly.
* **Glassmorphic Zoom HUD**: Gestures or preset buttons (`1x`, `2x`, `5x`) instantly invoke a transient, semi-transparent central zoom multiplier badge that floats elegantly and fades away after `1.2` seconds of inactivity.

---

## 📹 Video Recording Pipeline Specs

* **Resolution**: Full HD (1080p, `1920x1080` pixels, `16:9` ratio)
* **Frame Rate**: `30 FPS`
* **Bitrate**: High-clarity `10 Mbps` target
* **Container & Codec**: MPEG-4 (H.264 / AAC) with auto-orientation physical rotation telemetry support.

---

## 🛠️ Build and Installation

### Pre-requisites
* Android Studio Iguana+ / Gradle 8.0+
* Android SDK 31+ (Target SDK 34 / Calibrated on Android 16 API 36)
* A physical device supporting Camera2 Extensions (e.g., Google Pixel 8, Pixel 8 Pro).

### Direct Build & Install
Open your terminal inside the project directory and run:
```powershell
# Compile Kotlin source
.\gradlew.bat compileDebugKotlin

# Build & install directly onto your connected device
.\gradlew.bat installDebug
```

---

## 📱 How to Get the App (For Users)

If you are visiting this repository and want to run the app on your phone:
1. Go to the **[Releases](../../releases)** section on the right-hand sidebar of this repository.
2. Download the pre-compiled `app-debug.apk` file from the latest release.
3. Install the APK on your Android device (ensure "Install from Unknown Sources" is enabled in your settings).
