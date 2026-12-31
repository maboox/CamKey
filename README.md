# CamKey ⌨️📷

**Type on any desk and use your hand as a mouse — with just your phone's camera.**
Put the phone in front of you, rest your hands on the table, and type. CamKey tracks your fingers
(MediaPipe hand tracking, on-device, GPU-accelerated), detects which key you tapped, and sends it to
your computer as a real keyboard / mouse.

> [نسخه فارسی پایین‌تر است](#فارسی)

## Download
Every push builds automatically with GitHub Actions. Get the latest files from
**[Releases](../../releases/latest)**:

| File | What for |
|---|---|
| `CamKey.apk` | The Android app (Android 9+) |
| `CamKeyReceiver.exe` | PC receiver for **Wi-Fi / USB** on Windows |
| `camkey_receiver.py` | Same receiver for macOS / Linux (`pip install pynput`) |

## Connection modes
| Mode | PC software | Notes |
|---|---|---|
| **This phone (test)** | none | Try everything without a computer. Includes a typing **Practice** mode with WPM + accuracy. |
| **Bluetooth** | **none** | The phone becomes a real Bluetooth keyboard + mouse (HID). Pair it from the PC's Bluetooth settings. Some phones (a few Samsung/Xiaomi builds) block this profile — use Wi-Fi/USB there. |
| **Wi-Fi** | CamKey Receiver | Auto-discovers the PC on the same network, or enter its IP. |
| **USB cable** | CamKey Receiver + adb | Enable USB debugging. The receiver runs `adb reverse` automatically and the phone talks over the cable. |

## How to use
1. Stand the phone (landscape) in front of you, camera looking at your hands on the desk. Front camera is the default so you can see the screen.
2. **Calibrate → Hands on home row**: rest both hands, index fingers where F and J would be, hold still for a second. A virtual keyboard appears over your hands.
   For best accuracy print [`docs/keyboard_print.svg`](docs/keyboard_print.svg) and use **Printed keyboard – 4 points**.
3. Type! Tap fingers like on a real keyboard. Thumbs = Space. The key you hit flashes; the phone clicks/vibrates.
4. **Mouse mode** — open palm held for 1 s, the Mode button, or **volume-down**:
   - move your palm → cursor (relative, like a trackpad, with acceleration)
   - fist → "lift" the mouse to reposition
   - thumb + index pinch → left click / hold to drag
   - thumb + middle pinch → right click
   - index + middle out, move up/down → scroll

### Extras
- Sticky modifiers: tap Shift/Ctrl/Alt/Win once = next key, twice = lock, three times = off
- On-screen strip: Esc, Tab, arrows, Del, Home/End, F1–F12, Ctrl+C/V/Z, Alt+Shift (switch PC language)
- 🎤 Dictation (Persian or English) and 📋 send clipboard as typed text
- Volume-up = Backspace
- Smart finger-to-key correction, sympathetic-finger filter, auto re-align when hands rest
- Persian key labels and Persian practice sentences
- Settings: tap sensitivity, row spacing, mouse speed/acceleration, scroll, invert axes, auto mode (2 hands = keyboard, 1 hand = mouse), overhead camera mode, GPU on/off

## Build locally
```
gradle assembleRelease        # Gradle 8.7, JDK 17 (the hand model downloads automatically)
gradle testDebugUnitTest
```

## Honest limits
Camera typing is not as accurate as a real keyboard: expect a learning curve, good light helps a lot,
and the printed sheet + 4-point calibration gives the best results. Tune **Tap sensitivity** in Settings.

---

## فارسی

**CamKey** گوشی را به کیبورد و موس تبدیل می‌کند: گوشی را جلوی خودتان بگذارید، دست‌ها را روی میز بگذارید و تایپ کنید. دوربین انگشت‌ها را دنبال می‌کند، تشخیص می‌دهد کدام کلید را زدید و آن را به کامپیوتر می‌فرستد.

### دانلود
از بخش **[Releases](../../releases/latest)**: فایل `CamKey.apk` برای گوشی، و `CamKeyReceiver.exe` فقط برای حالت وای‌فای/USB روی ویندوز.

### روش‌های اتصال
- **فقط همین گوشی (تست):** بدون کامپیوتر همه‌چیز را امتحان کنید؛ حالت **تمرین** هم سرعت (کلمه در دقیقه) و دقت را نشان می‌دهد.
- **بلوتوث:** بدون نصب هیچ برنامه‌ای روی کامپیوتر؛ گوشی مثل یک کیبورد و موس بلوتوثی واقعی وصل می‌شود.
- **وای‌فای:** CamKey Receiver را روی کامپیوتر اجرا کنید؛ اپ خودش کامپیوتر را پیدا می‌کند.
- **کابل USB:** USB debugging را روشن کنید؛ Receiver خودش `adb reverse` را اجرا می‌کند.

### استفاده
۱. گوشی را افقی جلوی خودتان بگذارید طوری که دوربین دست‌ها را ببیند.
۲. «تنظیم کیبورد ← دست‌ها روی ردیف اصلی»: انگشت‌های اشاره روی جای F و J، یک ثانیه ثابت. برای دقت بیشتر فایل `docs/keyboard_print.svg` را چاپ کنید و حالت ۴ نقطه‌ای را بزنید.
۳. تایپ کنید؛ شست‌ها = فاصله.
۴. **حالت موس** (کف دست باز ۱ ثانیه، دکمه Mode یا دکمه کم کردن صدا): حرکت کف دست = نشانگر، مشت = برداشتن موس، نیشگون شست و اشاره = کلیک/درگ، شست و وسطی = کلیک راست، دو انگشت بالا/پایین = اسکرول.

امکانات بیشتر: کلیدهای کمکی چسبنده، نوار کلیدهای ویژه، گفتار به متن فارسی/انگلیسی، ارسال کلیپ‌بورد، دکمه زیاد کردن صدا = Backspace، اصلاح هوشمند کلید، برچسب فارسی و تنظیمات کامل.
