# CoC Quick Donator 🏆

A native Android background bot that automatically donates troops in Clash of Clans using screen capture + OpenCV template matching + Accessibility gesture injection. **No root required. No PC needed.**

## 📲 Download & Install

### Method 1: Direct APK Download (Easiest)
1. Go to the **[Releases](../../releases)** page
2. Download the latest `app-debug.apk`
3. On your Android phone, open the APK and tap **Install**
   - If prompted, enable **"Install from Unknown Sources"**

### Method 2: From GitHub Actions Artifacts
1. Go to **[Actions](../../actions)**
2. Click the latest successful build
3. Download `CoC-Quick-Donator-Debug` artifact

---

## ⚙️ Requirements

- Android **8.0+** (API 26)
- **No root** required
- Works on all Android devices with MediaProjection support (Android 5.0+)

---

## 🚀 Setup After Installation

### Step 1: Grant Permissions
Open the app and use the **Setup** tab to grant:
- ✅ **Overlay Permission** — floating status HUD above the game
- ✅ **Accessibility Service** — gesture injection for tapping donation buttons
- ✅ **Notifications** — keeps the background service alive (Android 13+)

### Step 2: Calibrate Screen Regions
1. Open Clash of Clans and navigate to the **Clan Chat** view
2. Switch to this app and tap **Calibrate**
3. Accept the screen capture dialog
4. Follow the prompts and tap each location on your screenshot:
   - Donation request bubble
   - Green Donate button  
   - Clan tab (bottom nav)
   - Clan settings gear
   - Leave Clan button
   - Confirm Leave button
5. Tap **Save**

### Step 3: Configure Troops
Go to the **Troops** tab and:
- Enable the troops you want to donate
- Set **Max Slots** per troop type
- Drag to set donation priority order

### Step 4: Run the Bot
1. Tap **Start Quick Donator** on the Setup tab
2. Accept the Screen Capture permission
3. Switch to Clash of Clans and play normally
4. A floating pill `● Running | 14 | 4:32` will appear on your screen

---

## 🎮 Features

| Feature | Details |
|---|---|
| **Auto-Detection** | OpenCV template matching every 300ms |
| **Gesture Injection** | AccessibilityService tap simulation |
| **Floating HUD** | Draggable status overlay showing donations + timer |
| **Troop Priority** | Configurable donation order with slot limits |
| **Auto-Leave** | Automatically leave clan after set time |
| **Live Log** | Activity log with export support |
| **Calibration** | Visual tap-to-calibrate screen region setup |
| **Test Match** | Live screenshot with highlighted OpenCV matches |

---

## 🛠️ Build From Source

```bash
git clone https://github.com/YOUR_USERNAME/coc-quick-donator.git
cd coc-quick-donator
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

---

## ⚠️ Important Notes

- **Replace placeholder template images** in `app/src/main/assets/templates/` with real cropped screenshots from your device before first use. The included PNGs are color-block placeholders.
- Bot works best on phones with **1080p screens** — calibration must be re-done if you change display resolution or font size.
- Clash of Clans is rendered via OpenGL — the bot reads pixels only, not UI nodes.

---

## 📁 Project Structure

```
app/src/main/
├── java/com/coc/autodonator/
│   ├── MainActivity.kt           # 4-tab UI (Setup, Troops, Settings, Log)
│   ├── BotService.kt             # Foreground service + main bot loop
│   ├── BotAccessibilityService.kt # Gesture injection (tap/swipe)
│   ├── ScreenCaptureManager.kt   # MediaProjection screen capture
│   ├── TemplateMatcher.kt        # OpenCV matchTemplate wrapper
│   ├── ConfigManager.kt          # SharedPrefs + calibration JSON
│   ├── OverlayPanel.kt           # Floating Compose overlay HUD
│   ├── CalibrationActivity.kt    # Screen calibration UI
│   └── models/TroopConfig.kt     # Data models
└── assets/templates/
    ├── request_bubble.png
    ├── donate_button.png
    ├── clan_tab.png
    ├── settings_gear.png
    ├── leave_clan.png
    └── troops/
        ├── barbarian.png
        ├── archer.png
        └── dragon.png
```
