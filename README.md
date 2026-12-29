# GHAITH — غيث (3D Desert Canyon Racing)

**Package:** `com.elkaddiri.rgaith`  
**Version:** `1.0.6` (`minSdk 24` · `targetSdk 35` · OpenGL ES 3.0)

## المطور / Developer
- **من تطوير:** مراد الكديري
- **Developed by:** Mourad El kaddiri
- **Email:** [elkaddirimourad@gmail.com](mailto:elkaddirimourad@gmail.com)
- **لفائدة:** غيث

## Download / تحميل التطبيق
- **Android APK (جاهز للتثبيت المباشر على الهاتف — v1.0.6):**  
  [GHAITH-v1.0.6-debug.apk](https://github.com/elkaddiri/GhaithRacing/raw/main/releases/GHAITH-v1.0.6-debug.apk)
- **Release APK (غير موقّع — v1.0.6):**  
  [GHAITH-v1.0.6-release-unsigned.apk](https://github.com/elkaddiri/GhaithRacing/raw/main/releases/GHAITH-v1.0.6-release-unsigned.apk)
- **Google Play Bundle (AAB — v1.0.6):**  
  [GHAITH-v1.0.6-release.aab](https://github.com/elkaddiri/GhaithRacing/raw/main/releases/GHAITH-v1.0.6-release.aab)

3D off-road desert canyon racing game for Android featuring a classic **Land Rover Defender 110** (license plate **`2234-A-9`**) racing against **11 AI desert rivals (12 racers total)** across **5 selectable 3D biomes**:
- **كانيون · CANYON** — Red-rock sandstone canyon, oasis river caustics & mesas
- **جبال الأطلس · MOUNTAINS** — Steep snow-capped Atlas peaks, alpine pines & cool sky
- **الصحراء · DESERT** — Wide sweeping golden Sahara sand dunes & palm oasis
- **طرق وعرة · OFF-ROAD** — Rough bumpy mud rally trail, 3 river crossings & mossy rocks
- **الساحل · COASTAL** — Coastal cliffs bordering a wide shimmering turquoise ocean

## Awards, Trophies & Rewards / الجوائز والاستحقاقات والمكافآت
- **Persistent Progression (`RewardsManager`):** Coins, medals (`🥇 🥈 🥉`), per-track personal records, win streaks & **6 Driver Ranks** (من *مبتدئ* إلى *أسطورة غيث*).
- **Daily Login Bonus:** Automatic daily streak reward (`+150` up to `+360` coins) upon launching the app.
- **12 Unlockable Achievements:** First Run, Podium Finish, Champion, Hat-Trick (3-win streak), Speed Demon (`118+ mph`), Nitro Master, Splash Master, Globe Trotter (all 5 tracks), Terrain King (win 3 biomes), Film Director (all 6 cameras), Overtaker, and Defender Veteran — with live golden unlock toasts & detailed finish-screen coin breakdown!

## Controls / التحكم
- **Circular Steering Wheel (مقود دائري افتراضي):** Smooth multi-touch Defender-style wheel with ±110° rotation, amber alignment stripe, live steer arc, self-centering return, and simultaneous `NITRO`/`BRK` support — ideal when sensors are OFF (also works as instant manual override when sensors are ON!).
- **Quick Toggle (`◀▶ أسهم` / `◎ مقود`):** Switch anytime during the race between the circular steering wheel and classic arrow buttons.
- **Full Phone Sensors (`SENS` toggle & `CAL ⌖`):** Gyroscope/Rotation Vector tilt steering, shake-to-nitro, proximity boost, ambient daylight mood, compass & haptics.

## Camera Modes / زوايا الكاميرا (`CAM`)
Switch live during the race using the **`CAM`** button at top-right:
1. **مطاردة · CHASE** — Classic close chase view showing the Defender 110 rear, spare tire, red flag & **`2234-A-9`** plate
2. **بعيدة · WIDE** — High wide rally view capturing the 12-car pack and surrounding biome
3. **غطاء المحرك · HOOD** — Bonnet-mounted camera looking over the bull-bar & A-pillar snorkel
4. **أرضية سريعة · LOW** — Ground-hugging high-speed bumper lens with extra terrain vibration
5. **جانبية · SIDE** — Dramatic low 3/4 side action shot alongside the snorkel, side ladder & knobby tires
6. **سينمائية · DRONE** — Auto-director cycling every 5.5s through sweeping drone orbit, front 3/4 hero shot (front **`2234-A-9`** plate), side tracking boom & aerial chopper view

## Features
- **Classic Land Rover Defender 110** (Keswick olive-green + limestone cream safari roof, rear spare tire, 3-piece round taillight clusters, expedition roof rack with jerry cans & sand ladders, side ladder, snorkel, front bull-bar, and stamped **`2234-A-9`** license plate).
- **Circular Steering Wheel + Arrow Buttons** for comfortable sensor-free play.
- **6 Live Camera Modes** with instant switching, dynamic FOV, suspension feel & Arabic/English toast banner.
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
