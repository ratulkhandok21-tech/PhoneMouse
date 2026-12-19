# Phone Mouse — Android phone ke Windows PC-r mouse banan

Phone-er screen touchpad hoye jay. Duita mode ache:

| Mode | Windows-e ki lagbe | Kemon |
|---|---|---|
| **Bluetooth** | Kichu na — Windows phone-ke normal Bluetooth mouse hisabe dekhe | Shobcheye shohoj, cable lagbe na |
| **USB cable / Wi-Fi** | `windows/PhoneMouse.bat` chalate hobe | Bluetooth kaj na korle (kichu phone-e HID mode bondho thake) |

Phone-e **Android 9 ba tar beshi** lagbe.

---

## 1. APK banano (ekbar-i korte hobe)

### Upay A — Android Studio diye
1. [Android Studio](https://developer.android.com/studio) install korun.
2. **File > Open** → ei `PhoneMouse` folder select korun. Sync shesh hote din (prothombar internet lagbe, kichu minute).
3. Phone-e **Developer options > USB debugging** on kore cable lagan, upore ▶ **Run** chapun. App phone-e install hoye jabe.
   (Ba **Build > Build APK(s)** → `app/build/outputs/apk/debug/app-debug.apk` phone-e copy kore install korun.)

### Upay B — Android Studio chara, GitHub diye
1. GitHub-e notun repository khulun, ei folder-er shob file upload korun (`.github` folder shoho).
2. Repository-r **Actions** tab-e jan → "Build APK" run hobe (na hole **Run workflow** chapun).
3. ~3-5 minute pore run-er nicher **Artifacts** theke `PhoneMouse-apk` download korun → vitorer `.apk` phone-e install korun
   ("Install unknown apps" allow korte hote pare).

---

## 2. Bluetooth diye use (recommended)

1. Phone-e app khulun → **Bluetooth** select korun → permission **Allow** korun.
2. **Make visible** chapun.
3. Windows-e: **Settings > Bluetooth & devices > Add device > Bluetooth** → apnar phone-er nam select korun → dui screen-e code mile gele confirm.
4. Status-e sobuj dot + "Connected" dekhle touchpad use korun.
5. Porer bar: shudhu app khulun, **Connect to PC** chapun → PC select korun.

**Kaj na korle:**
- Phone ager theke PC-te pair kora thakle (gaan shona / Phone Link er jonno) — Windows-e oi phone **Remove device** kore abar upor-er step gula korun. Ager pairing-e mouse service chilo na.
- "This phone does not allow Bluetooth mouse mode" dekhale apnar phone company HID feature bondho rekheche → USB cable / Wi-Fi mode use korun.
- App-ta khola rakhun (screen on thakbe automatically).

---

## 3. USB cable diye use

1. PC-te `windows` folder-ta rakhun (`PhoneMouse.bat` ar `PhoneMouse.ps1`).
2. Phone-e app khule **USB cable / Wi-Fi** mode select korun.
3. Cable diye phone PC-te lagan.
4. Phone-e **Settings > Network / Connections > Hotspot & tethering > USB tethering** ON korun.
   (Cable na lagale ei option dhusor/off thake.)
5. PC-te `PhoneMouse.bat` double-click korun. Script nije phone khuje nebe → "Connected!" dekhabe.

adb (USB debugging) thakle seta-o automatically use hoy, kintu dorkar nei.

## 4. Wi-Fi diye use
Phone ar PC ek-i Wi-Fi-te rakhun → app-e **USB cable / Wi-Fi** mode → `PhoneMouse.bat` chalan → app-e dekhano `wlan0` er IP type korun.
Windows Firewall jiggesh korle **Allow** korun.

---

## Controls

| Ki | Kaj |
|---|---|
| Touchpad-e angul tana | Cursor move |
| **LEFT** button tap | Left click |
| **RIGHT** button tap | Right click |
| Dan pasher **SCROLL** strip-e upor/niche swipe | Scroll |

Nicher **Speed** slider diye cursor-er speed komano/barano jay.

## Air mouse (gyroscope)

Nicher **Air mouse** switch on korun. Tarpor phone TV remote-er moto PC screen-er dike tak kore dhorun:
- Phone **bame/dane ghurale** → cursor bame/dane
- Phone-er matha **upore/niche helale** → cursor upore/niche
- Click-er jonno LEFT/RIGHT button, scroll-er jonno SCROLL strip ager motoi kaj kore
- Phone niche rakhar age switch off korun
- Speed slider air mouse-er speed-o bodlay

Phone-e gyroscope na thakle app nije nije **tilt mode** use kore: switch on korar shomoy phone jevabe dhora thake seta "rest" position; oi jayga theke jedike helaben cursor sedike chaltei thakbe. Rest position reset korte switch off kore abar on korun.

Phone sojha (upright) dhorleo ba shuye (flat) dhorleo bame/dane ghuranor kaj ek-i rokom hoy, karon app gravity sensor diye bujhe "upor" kon dik.

## Project-e ki ache
- `app/src/main/java/com/phonemouse/BluetoothMouse.java` — Bluetooth HID mouse (Android `BluetoothHidDevice` API)
- `app/src/main/java/com/phonemouse/NetworkMouse.java` — USB/Wi-Fi mode-er TCP server (port 5050)
- `app/src/main/java/com/phonemouse/TouchpadView.java` — touchpad (shudhu cursor move)
- `app/src/main/java/com/phonemouse/AirMouse.java` — gyroscope / gravity / accelerometer diye air mouse
- `windows/PhoneMouse.ps1` + `PhoneMouse.bat` — Windows helper (kono install lagbe na, Windows-er PowerShell diye chole)
