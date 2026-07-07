# CareBells Kiosk

Android WebView kiosk. Loads `https://test.carebells.com`, fullscreen with no system bars, media volume floored at 60%, camera/mic/location auto-granted, login session persisted. Device lockdown (home/recents/status bar/other apps) is enforced by your MDM single-app kiosk. No Fully Kiosk, no PLUS license.

Package: `de.carebells.kiosk`

---

## Behaviour

- Home URL: `https://test.carebells.com`
- Fullscreen: sticky immersive, status and navigation bars hidden. MDM kiosk also removes them at system level.
- Orientation: landscape.
- Volume: media stream forced to at least 60%. Volume-up raises it, volume-down stops at the 60% floor and cannot go lower. A background watcher re-clamps if anything else tries to drop it.
- Permissions: camera, microphone, location auto-granted to the page, no prompts. File picker enabled for uploads.
- Login: cookies, localStorage and form data persisted to disk. After the first sign-in the session survives reloads, idle reloads and reboots, so staff and residents are not asked to log in again.
- Autoplay: on (Bella speaks without a tap).
- Zoom: off.
- Reload: only after 60 min of no touch, never mid-call.
- Back button: navigates web history, never exits.
- Boot: relaunches after restart (MDM also relaunches the locked app).

Tunable constants are at the top of `MainActivity.java`, including `VOLUME_FLOOR_FRACTION`.

---

## Get a signed APK (GitHub Actions, no local tools)

1. Generate the keystore once:
   ```
   keytool -genkey -v -keystore carebells.jks -keyalg RSA -keysize 2048 -validity 10000 -alias carebells
   ```
   Keep the file and both passwords. Losing them blocks all future updates.

2. Base64-encode it:
   ```
   base64 -w0 carebells.jks > carebells.jks.b64        # Linux
   base64 carebells.jks | tr -d '\n' > carebells.jks.b64   # macOS
   ```

3. Create a GitHub repo, push this folder (so `settings.gradle` sits at repo root).

4. Repo, Settings, Secrets and variables, Actions. Add four secrets:
   - `KEYSTORE_BASE64` = contents of `carebells.jks.b64`
   - `KEYSTORE_PASSWORD`
   - `KEY_ALIAS` = `carebells`
   - `KEY_PASSWORD`

5. Actions tab, Build Signed Release APK runs on push. Download the `carebells-kiosk-release-apk` artifact. Inside is `app-release.apk`.

Local alternative: open in Android Studio, or
```
./gradlew assembleRelease -PKEYSTORE_FILE=/abs/path/carebells.jks \
  -PKEYSTORE_PASSWORD=*** -PKEY_ALIAS=carebells -PKEY_PASSWORD=***
```

---

## Login persistence, the honest limit

WebView has no Chrome-style "save password" popup. What this app does instead is keep the session: once the user logs in, the auth cookie and local storage are written to disk and reused, so they stay logged in across restarts. For most sites that is exactly the desired result.

True saved-password autofill needs an autofill service (e.g. Google) enabled on the device, and inside a single-app kiosk that popup usually will not appear. Do not rely on it. Rely on session persistence. If `test.carebells.com` uses a short session timeout, lengthen it server-side so tablets are not forced to re-login.

---

## MDM setup (ManageEngine, Device Owner)

1. Add `app-release.apk` to App Repository as an Enterprise app.
2. Push to the tablet group (silent install).
3. Kiosk, Single App, `de.carebells.kiosk`.
4. App Management, CareBells, Permissions: set CAMERA, RECORD_AUDIO, LOCATION to auto-grant.
5. Restrictions: disable OS/app auto-updates, factory reset, safe mode. Leave volume control to the app (do not also lock volume in MDM, or the 60% floor logic and the MDM lock will fight).

---

## JSON mapping and dropped Fully Kiosk features

Carried over: start URL, keep-screen-on, immersive/no bars, show-over-lockscreen, camera/mic/location auto-grant, autoplay, zoom off, context-menu off, no popups, mixed-content compatibility, default cache, idle reload, reload-on-error, crash-reload, back-navigates-history, launch-on-boot, third-party cookies.

Added beyond the JSON, per request: 60% media volume floor, file picker, persistent login session.

Dropped (Fully Kiosk engine only, no WebView equivalent): motion/face/movement/beacon detection, screensaver, Remote Admin, Fully Cloud, MQTT, REST, barcode/NFC, all knox*, volumeLicenseKey, kioskPinEnc, remoteAdminPasswordEnc, exit gesture/PIN.

Enforced by MDM, not the app: home button, volume buttons hardware block (the app instead floors volume), status bar, notifications, other apps, advanced kiosk protection, device admin.

Checkout More info and my portfolio at LaSahil.in
