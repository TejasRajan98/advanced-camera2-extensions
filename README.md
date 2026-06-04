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

### ✨ 5. Cinematic 10-bit HDR Video Recording (HLG10) & Viewfinder
* **HEVC 10-bit HLG Pipeline**: When HDR video is enabled, the pipeline dynamically binds `DynamicRangeProfiles.HLG10` to the camera capture configurations (Android 13+).
* **Hardware Panel HDR Calibration**: Viewfinder preview dynamically switches the activity window to high-dynamic-range rendering mode (`ActivityInfo.COLOR_MODE_HDR`). This commands the OLED screen to expand its brightness headroom, allowing you to see the real-time HDR preview highlights glow natively on your screen.
* **Dual HDR/SDR Toggle**: A dynamic `✨ HDR10` vs `✨ SDR` status pill sits in the header to instantly swap hardware parameters and color profiles on the fly.

---

## 📹 Video Recording Pipeline Specs

* **Resolution**: Full HD (1080p, `1920x1080` pixels, `16:9` ratio)
* **Frame Rate**: `30 FPS`
* **Video Encoding Bitrates**: 
  * **HDR ON**: `15 Mbps` (`15_000_000` bps) target for smooth color gradients
  * **SDR ON**: `10 Mbps` (`10_000_000` bps) target
* **Video Codecs**:
  * **HDR ON**: HEVC / H.265 Main 10-bit (`HEVCProfileMain10` & `HEVCMainTierLevel4`)
  * **SDR ON**: H.264 / AVC 8-bit
* **Container & Audio**: MPEG-4 container with AAC audio (`MIC` source) and orientation telemetry support.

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
