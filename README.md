# HueAlarmSync (Bridge Pro · CLIP v2 HTTPS)

Syncs your Philips Hue lights to the **first alarm of the day** from Android's system Clock app over your local LAN using **Philips Hue Bridge Pro (`BSB003`) CLIP v2 HTTPS API** — no cloud, no Hue account, no subscriptions.

## Hue Bridge Pro Requirements (HTTPS & TOFU Certificate Pinning)
- **HTTPS only (port 443):** Hue Bridge Pro (`BSB003`) does not serve plain HTTP (port 80 returns 301) and drops legacy v1 control endpoints. `network_security_config.xml` sets `cleartextTrafficPermitted="false"`.
- **TOFU SHA-256 certificate pinning:** Bridge Pro serves a self-signed Signify certificate (`OU=BSB003`). During pairing, the app performs a one-shot Trust-On-First-Use handshake to capture and store the leaf certificate's SHA-256 fingerprint (displayed in the UI). Every subsequent HTTPS call verifies an exact constant-time SHA-256 match—no permanent trust-all `TrustManager` is ever kept in memory.
- **Re-pair / Reset Pin:** If your bridge is replaced or regenerates its certificate, HTTPS calls fail with a pin mismatch message. Tap **Re-pair / Reset Pin** to clear the stored key and pin, then pair again.
- **CLIP v2 authentication:** Sends your pairing key in the `hue-application-key` HTTP header. Pairing calls `POST https://<bridge-ip>/api` with `{"devicetype":"hue_alarm_sync#android","generateclientkey":false}`.

## CLIP v2 Endpoints Used
- `GET /clip/v2/resource/room` & `GET /clip/v2/resource/zone` — resolves each room/zone UUID and its `grouped_light` service UUID.
- `GET /clip/v2/resource/scene` (plus optional `GET /clip/v2/resource/smart_scene`) — filters scenes by `group.rid` matching the selected room/zone UUID.
- `PUT /clip/v2/resource/scene/<scene-uuid>` — activates a scene with `{"recall":{"action":"active","duration":<ms>}}`.
- `PUT /clip/v2/resource/smart_scene/<uuid>` — activates a smart scene with `{"recall":{"action":"activate"}}`.
- `PUT /clip/v2/resource/grouped_light/<grouped-light-uuid>` — fallback built-in fade:
  1. `{"on":{"on":true},"dimming":{"brightness":1.0},"color_temperature":{"mirek":500},"dynamics":{"duration":0}}`
  2. Pause ~1 second, then `{"on":{"on":true},"dimming":{"brightness":100.0},"color_temperature":{"mirek":250},"dynamics":{"duration":<ms>}}`
- **Multi-status error checking:** Inspects the CLIP v2 JSON `errors` array even on HTTP `200` and `207` responses.

## Controls & Scheduling Features
- **Optional trigger checkboxes:**
  - **Live alarm-change sync (`NEXT_ALARM_CLOCK_CHANGED`):** Re-evaluates and reschedules whenever your Clock alarm changes.
  - **Daily scheduled sync:** Runs once per day at a configurable time (default **4:00 AM**) via a built-in time picker.
- **Sync Now button:** Immediately reads `AlarmManager.getNextAlarmClock()`, checks active days and the first-alarm-of-the-day rule, and reschedules the trigger.
- **Active Days (Mon–Sun):** Defaults to **workdays (Mon–Fri)**. Unchecked days are skipped and clearly shown in the **Tracked Alarm Info** box.
- **Configurable Sequence Timing:** Default **15 min** before alarm, **20 min** duration (peaks 5 min after the alarm). Because CLIP v2 uses milliseconds, the old v1 109-minute cap is removed (UI caps at 240 min).
- **Scene / Sequence Dropdown:** Defaults to **"Sunrise"** if present on the bridge, otherwise **"Built-in Sunrise Fade (warm to bright)"**.
- **Tracked Alarm Info Box:** Displays next alarm time and day, active/skipped day check, computed trigger time (`alarm − offset`), selected sequence, and last sync timestamp/status.

## Build & Sideload in Android Studio
1. Create a folder named `HueAlarmSync/` and copy every file above into its matching path.
2. Open the folder in **Android Studio** (Ladybug or newer) and wait for Gradle sync to finish.
3. Enable **Developer Options** and **USB Debugging** on your Android phone, connect via USB (or Wireless Debugging), and click **Run ▶**.

## First-Time Setup
1. Find your Bridge Pro IP in the Philips Hue app (**Settings → Hue Bridges → (i)**) or your router's DHCP client list.
2. Open **HueAlarmSync**, enter the Bridge IP, press the **physical button** on your Hue Bridge Pro, and tap **Pair with Bridge**.
3. Confirm the pinned **SHA-256** fingerprint is displayed, choose your bedroom room/zone and scene, and tap **Test Sunrise (10s)**.
4. Toggle **Enable Sunrise Sync** ON and tap **Sync Now**.

## Permissions & Conditional Battery Optimization
- **Exact Alarms (Android 12+):** Grant via **Allow Exact Alarms** so the scheduled sunrise trigger fires on time.
- **Battery Optimization (Conditional):**
  - When **live alarm-change sync** is enabled, set battery usage to **Unrestricted** (and add **HueAlarmSync** to **Never sleeping apps** on Samsung One UI).
  - When **only daily scheduled sync** is enabled (live alarm-change sync unchecked), **Unrestricted battery optimization is not required** and the prompt is hidden automatically.
