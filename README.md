# GHAITH — غيث (3D Desert Canyon Racing)

**Package:** `com.elkaddiri.rgaith`  
**Version:** `1.0.3` (`minSdk 24` · `targetSdk 35` · OpenGL ES 3.0)

## المطور / Developer
- **من تطوير:** مراد الكديري
- **Developed by:** Mourad El kaddiri
- **Email:** [elkaddirimourad@gmail.com](mailto:elkaddirimourad@gmail.com)
- **لفائدة:** غيث

## Download / تحميل التطبيق
- **Android APK (جاهز للتثبيت المباشر على الهاتف — v1.0.3):**  
  [GHAITH-v1.0.3-debug.apk](https://github.com/elkaddiri/GhaithRacing/raw/main/releases/GHAITH-v1.0.3-debug.apk)
- **Release APK (غير موقّع — v1.0.3):**  
  [GHAITH-v1.0.3-release-unsigned.apk](https://github.com/elkaddiri/GhaithRacing/raw/main/releases/GHAITH-v1.0.3-release-unsigned.apk)
- **Google Play Bundle (AAB — v1.0.3):**  
  [GHAITH-v1.0.3-release.aab](https://github.com/elkaddiri/GhaithRacing/raw/main/releases/GHAITH-v1.0.3-release.aab)

3D off-road desert canyon racing game for Android featuring a classic **Land Rover Defender 110** (license plate **`2234-A-9`**) racing against **11 AI desert rivals (12 racers total)** across **5 selectable 3D biomes**:
- **كانيون · CANYON** — Red-rock sandstone canyon, oasis river caustics & mesas
- **جبال الأطلس · MOUNTAINS** — Steep snow-capped Atlas peaks, alpine pines & cool sky
- **الصحراء · DESERT** — Wide sweeping golden Sahara sand dunes & palm oasis
- **طرق وعرة · OFF-ROAD** — Rough bumpy mud rally trail, 3 river crossings & mossy rocks
- **الساحل · COASTAL** — Coastal cliffs bordering a wide shimmering turquoise ocean

## Features
- **Classic Land Rover Defender 110** (Keswick olive-green + limestone cream safari roof, rear spare tire, 3-piece round taillight clusters, expedition roof rack with jerry cans & sand ladders, side ladder, snorkel, front bull-bar, and stamped **`2234-A-9`** license plate).
- **Realistic OpenGL ES 3.0 PBR Rendering:**
  - `2048×2048` real-time PCF directional shadow mapping
  - Cook-Torrance GGX PBR lighting + Fresnel sky reflections
  - `512×512` procedural Voronoi cracked desert road & stratified sandstone cliff normal maps
  - Animated oasis water surface with Voronoi caustics, reflections & foam
  - Backlit tattered cloth flag with Subsurface Scattering (SSS)
  - Offscreen HDR bloom + ACES filmic tone mapping + volumetric dust fog & god rays
- **Full Hardware Sensor Gameplay (`SensorController`):**
  - `Game Rotation Vector` / `Rotation Vector` / `Gyroscope` smooth tilt steering + pitch brake/nitro
  - `Linear Acceleration` / `Accelerometer` shake-to-boost & orientation fallback
  - `Proximity Sensor` wave-over-top hands-free nitro boost
  - `Ambient Light Sensor` dynamic sun elevation & golden dusk mood
  - `Magnetometer` compass heading readout
  - `Vibrator` / `VibratorManager` tactile haptic feedback
  - Touch controls always work as an instant manual override (`SENS` toggle & `CAL ⌖` button)

## Build
```bash
gradle assembleDebug assembleRelease bundleRelease --no-daemon
```
