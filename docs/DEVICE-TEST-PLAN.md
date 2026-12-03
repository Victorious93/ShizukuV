# On-device test plan (Victorious Framework)

> **Status: a plan, not a result.** Nothing in this file has been run. As of `master` `5cbe343` no one has executed the ShizukuV service
> on Android ([VERIFICATION.md](VERIFICATION.md), "NOT done"). Every expected result below is derived from the source and
> [ARCHITECTURE.md](ARCHITECTURE.md), so a failing test may mean the code is wrong **or** this plan is. Record what you observe, not what is expected.

## 0. Read this first: two blockers

1. **The client app (`:harness`) has been written but has never run on a device.** It compiles, passes lint and 17 JVM unit tests (argument
   parsing, preset safety), and its APK is debug-signed, nothing more. Treat a harness defect as possible: if a result looks wrong, check the
   harness before blaming the service. Section 9 says how to build and use it. Phases 1, 2, 6, 7, 8, 9 do not need it.
2. **Debug builds only.** There is no production signing key yet ([RELEASE-SIGNING.md](RELEASE-SIGNING.md)). Test the debug APK. Phase 9
   repeats the install tests with a signed release once a key exists.

## 1. Devices

| Device | Needed for | Why |
|---|---|---|
| A: Android 11 or later, **not rooted** | P1 (computer and wireless debugging), P2 to P8 | the common case; ADB (shell) privilege |
| B: **rooted** (Magisk, KernelSU or APatch) | P1 root start, backend policy tests, [ROOT-MODULE.md](ROOT-MODULE.md) | only way to test the `root` backend |
| C: Android 7.0 to 10 (API 24 to 29) | P1 computer start, P2, P9 | `minSdk` is 24; wireless debugging pairing does not exist before 11 |

One device (A) is the minimum for any claim about the ADB path. Without B, say "root path unverified". Without C, say "below Android 11 unverified".
[Guessing] Prefer the newest Android you can get for A, because `targetSdk` is 36 and newer releases are where target-level behaviour changes bite. OEM battery managers will also affect boot and background tests, so note the make and model.

## 2. Test build and evidence

Use the artifact from `scripts/release-artifacts.sh` and record the line from `BUILD-INFO.txt` and `SHA256SUMS` in your result sheet, so a result
is tied to one build. Install with `adb install -r shizukuv-*-debug.apk`.

Capture for **every failure** (and for the S1, S2, S3 and R1 passes, so they are comparable):

```sh
adb logcat -d > logcat.txt                 # run `adb logcat -c` before each test
adb shell ps -A | grep -i shizukuv         # exact process name is not documented here; match loosely
adb shell dumpsys package com.victorious.shizukuv | grep -E 'versionName|firstInstallTime|lastUpdateTime'
```

Plus a screenshot of the Status and Diagnostics screens. Result sheet columns: ID, device, build, PASS / FAIL / BLOCKED / NOT RUN, observed, evidence file.

## 3. Phase 0 and 1: install and start

| ID | Steps | Expected |
|---|---|---|
| I1 | Install the debug APK | Launcher label `ShizukuV`, stamp icon, application id `com.victorious.shizukuv`, dark neon theme, no light theme even with system light mode, English UI |
| I2 | Install **official Shizuku** (if you have it) beside ShizukuV | Both install; neither shows the other's state; an app built for official Shizuku does **not** discover ShizukuV ([COMPATIBILITY.md](COMPATIBILITY.md)) |
| S1 | Start with the computer: run the adb command shown on the Status screen | Status shows running, mode ADB (shell); Diagnostics shows a successful last start |
| S2 | Android 11+: enable Developer options and Wireless debugging, pair with the pairing code, tap Start | Same as S1. Repeat 5 times (stop, start) and watch logcat for repeated mDNS discovery start/stop warnings; none should leak ([ARCHITECTURE.md](ARCHITECTURE.md) notes the old code leaked the listener) |
| S3 | Device B: allow the root prompt, tap Start | Status shows running, mode root |
| S4 | Deny the root prompt (device B), then start Wireless debugging with it switched off | Start fails; Diagnostics names a reason (root denied / discovery timeout / and so on) and a recovery text; **Retry start** works after you fix it |
| S5 | Reboot device A with no boot start configured | Service is **not** running after boot; app says so. This is documented Android behaviour without root |
| S6 | Settings, Start on boot: enable one debugging option at a time; reboot | Only the options you enabled change; "Restore previous values" restores them **without** overwriting a value you changed by hand in between (test that case explicitly) |
| S7 | Device B with the root module installed ([ROOT-MODULE.md](ROOT-MODULE.md)); reboot | Service starts at boot; `/data/local/tmp/shizukuv-module.log` records it |
| S8 | Open an app's permission request while the service is **stopped** | No ANR, no freeze of the main thread; the request ends denied after the wait, never "granted"; this is the old `waitForBinder` defect |
| S9 | Enable a boot start option and reboot once. Android sends both `LOCKED_BOOT_COMPLETED` and `BOOT_COMPLETED`, so one reboot exercises the overlap (a shell cannot send these protected broadcasts) | Diagnostics and logcat show **one** start attempt, not two (single flight) |

## 4. Phase 2: legacy full access via `rish`

Needs a terminal app (for example Termux). Follow [USER_MANUAL.md](USER_MANUAL.md) section 7.

| ID | Steps | Expected |
|---|---|---|
| L1 | Export `rish` and the dex; set `RISH_APPLICATION_ID=<terminal package>`; run `rish` **before** approving the app | Denied or a permission request; no shell |
| L2 | Approve the terminal app with **Legacy full access** (the UI shows it in red); run `rish`, then `id` | One line naming the privilege; `id` shows uid 2000 (shell) in ADB mode or uid 0 in root mode; `RISH_QUIET=1` hides the line |
| L3 | Revoke the terminal app in the Apps screen while a `sleep 600` runs in `rish` | The `rish` session ends; `ps` shows no leftover child of that session; the next `rish` is denied |
| L4 | Check Activity after L2 and L3 | Authorization changes are listed. Commands run through legacy access are **not** listed (documented limit) |

## 5. Phase 3 to 5: controlled API (needs the harness)

All of these use the harness from section 9. If it cannot be installed or does not start, mark BLOCKED, not PASS.

**Grants** (`docs/ARCHITECTURE.md`, "Authorization model")

| ID | Steps | Expected |
|---|---|---|
| G1 | Request `diagnostics.read` and approve **Until the service stops**; call `diagnostics.read`; stop and restart the service; call again | First call ok; after restart `DENIED` (not persisted) |
| G2 | Approve **15 minutes**; call; set the device clock **forward** an hour; call | Still counted by monotonic time, so the clock change must **not** extend or end it early; after 15 real minutes `EXPIRED` |
| G3 | Approve **Until revoked**; reboot (with a start method that survives it); call | Still allowed (persisted in `shizukuv_grants.json`) |
| G4 | Approve **Ask me for each operation**; call twice | A prompt each time; one approval covers one request; leaving it unanswered ends `APPROVAL_TIMEOUT`; tapping Deny ends `APPROVAL_DENIED` |
| G5 | Approve fewer capabilities than requested (untick one) | The unticked capability returns `DENIED`; the granted ones work; the app cannot widen it by asking again silently |
| G6 | Install the harness signed with a **different key** under the same package name (uninstall first) | Previous grant is gone; new requests start fresh. Also: update over an existing install with another key must fail at install (Android refuses) |
| G7 | Scoped grant only, then try `shell.exec` and raw Binder forwarding | `DENIED` / not reachable; a scoped grant never implies legacy access |

**Operations and policy** (`bridge-contract-v1.json`; error codes are the contract's)

| ID | Steps | Expected |
|---|---|---|
| F1 | Approve root `/storage/emulated/0/Download`; `files.list`, `files.stat`, `files.read`, `files.write`, `files.mkdir`, `files.delete` inside it | Each works with `files.read` / `files.write` as granted |
| F2 | Paths: `/data/data/<any app>`, `/proc/self`, `/system/bin`, `/storage/emulated/0/Download/../Android`, a path with a NUL, a relative path | Each `PATH_OUT_OF_SCOPE` or `INVALID_ARGUMENT`; **never** `NOT_FOUND` for a protected path (scope is checked before existence) |
| F3 | In the approved root create a symlink as the **last** component pointing outside it (`adb shell ln -s /data/local/tmp x`), then `files.read` on it | Refused. Also try an intermediate-directory symlink: the plan expects this to be **caught by canonical resolution**; the documented residual risk is only a swap *between* check and open (TOCTOU), which this plan does not try to race |
| F4 | A file larger than the configured limit | `TOO_LARGE` |
| T1 | `settings.get` for each allow-listed key; `settings.put window_animation_scale 0.5` then restore `1.0` | Works; value visibly changes and is restored |
| T2 | `settings.put` for `adb_enabled`, `airplane_mode_on` (read-only keys) and for a key not on the list | `UNSUPPORTED_OPERATION` |
| T3 | `settings.put screen_brightness 999`, `font_scale 5`, and a value with a shell metacharacter (`1;reboot`) | `INVALID_ARGUMENT`; nothing changes, device does not reboot |
| P1 | `packages.list`, `packages.info` | Works with `packages.read` |
| P2 | `packages.setEnabled` and `packages.forceStop` on a throwaway test app | Works with `packages.manage`; re-enable it afterwards |
| P3 | Same on `com.android.settings`, `com.android.systemui`, `com.google.android.gms`, `com.victorious.shizukuv` | `DENIED` (protected package) |
| B1 | Request backend `root` on the ADB-mode service (device A) and `adb` on the root-mode service (device B) | `BACKEND_POLICY`. Confirm in `ps`/logcat that **no `su` was run** as a fallback |
| X1 | `shell.exec` with a short command, then one that exceeds `timeout_ms` | Output returned; the long one `TIMEOUT` and the process is gone afterwards |
| X2 | Fire many requests at once from one app | Some may return `OVERLOADED`; the service stays responsive; no crash |

**Revocation** (`docs/ARCHITECTURE.md`)

| ID | Steps | Expected |
|---|---|---|
| R1 | Start a long `shell.exec` (`sleep 600`), revoke that app from the manager | Call ends `CANCELLED`/`REVOKED`; `ps` shows the process killed; its output is not delivered |
| R2 | Revoke while a timed grant has time left, then call | `REVOKED` / `DENIED`; no return of access when time would have remained |
| R3 | **Revoke all access and stop managed work** (Status or Diagnostics) with two apps active | Every app denied; queued and running operations cancelled |
| R4 | Documented limits: run `nohup sleep 600 &` inside a `shell.exec`, then revoke | The detached process **may survive** (documented). On Android 13+ the process group is killed; below that only the direct child. Record what you see |

## 6. Phase 6 to 8: manager UI, history, profiles

| ID | Steps | Expected |
|---|---|---|
| U1 | Screenshot Status, Apps, App detail, Activity, Diagnostics, Settings, approval dialog | Dark neon palette only; no untranslated or upstream "Shizuku" branding where ShizukuV is meant; nothing clipped |
| U2 | System font size and display size at maximum; rotate; split-screen | No truncated buttons that hide the Deny/Revoke choice |
| U3 | TalkBack on the approval dialog | Capabilities, duration choice and the red legacy warning are announced; Deny is reachable |
| U4 | Contrast: view the screens in bright light or with a contrast checker on screenshots | Record text/background pairs that look too low; [Guessing] cyan on dark is fine, magenta small text may not be |
| H1 | After F1 and X1, open Activity | Entries have time, app, capability, request id, duration, outcome. File **paths** appear; file **contents** and command **arguments** never do |
| H2 | Run `shell.exec` with `echo SECRET123`, then search the Activity screen and the exported report; also search logcat | `SECRET123` appears in neither the Activity screen nor the export (the design guarantees this). Logcat is **not** covered by that guarantee: record whether it appears there as a finding, not as a pass/fail |
| H3 | **Export redacted report** | Share sheet opens; nothing is sent automatically; file contains no key, pairing code or content |
| D1 | Diagnostics after S4 | Last start result shows the reason and what to do |
| Q1 | Import the example profile; review; apply; **Undo last applied profile** | Each change and capability is shown first; undo restores previous values |
| Q2 | Apply a profile, change one of its settings by hand, then undo | Undo warns that the value changed and does not clobber it |
| Q3 | Import a profile containing extra fields (keys, grants) | Extra fields ignored |

## 7. Phase 9: install, update, signing

| ID | Steps | Expected |
|---|---|---|
| N1 | `adb install -r` a newer debug build over an older one | Succeeds, grants and history survive (same debug key) |
| N2 | Debug build installed, then install a release build signed with another key | Android refuses (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Expected, and the reason to decide the real key before the first release |
| N3 | When a real key exists: install the signed `-release.apk`; check `apksigner verify --print-certs` fingerprint against the one you recorded | Installs; fingerprint matches |
| N4 | Install the unsigned release | Android refuses. Expected |

## 8. Go / no-go for handing an APK to anyone

**Block distribution if any of these is not true:**

1. S1 or S2 passes on device A, and Status reports the true privilege mode.
2. L2 and L3 pass (legacy access works, and revocation really ends it).
3. G1 to G5, F2, T2, T3, P3, B1, R1 and R3 pass (needs the harness).
4. No crash, ANR or leaked permission in logcat across the whole run.
5. H2 passes (no secret in history or export).

**May ship with a written caveat:** root start and boot module unverified without device B; below Android 11 unverified without C; U2 to U4
cosmetic findings; any item in "Known gaps" below.

**Known gaps this plan does not close:** the check-to-open symlink race (documented, not fixed); no emulator or CI device farm, so every run is manual;
cross-repository integration (DroidCommand-AI, File-Manager, VictorSuite) is separate and needs each project's own Android transport; the harness itself has only been compiled and unit-tested, never run.

## 9. The harness (`:harness`)

A small Android app (`com.victorious.shizukuv.harness`) that depends on `:bridge-sdk` only, so it exercises the same code a client app will use.
It uses framework views only (no AndroidX or Material), declares no legacy permission, and decides nothing: it shows what the service answers.

**Status: compiled, lint clean (`:harness:lintDebug`, no issues), 17 unit tests pass (`ArgParserTest`,
`PresetsTest`). Never installed or run on a device.** The tests cover only the pure logic (argument parsing, preset safety), not the screen,
the Binder calls or the listeners.

Build and install:

```
export ANDROID_HOME=/opt/android-sdk
./gradlew :harness:assembleDebug
adb install -r harness/build/outputs/apk/debug/harness-debug.apk
```

The APK is signed with the committed debug key, so the Android signature check treats it as the same developer as the debug manager. It is not
picked up by `scripts/verify-apk.sh` or `scripts/release-artifacts.sh` (they scan `manager/build/outputs/apk`) and must never be distributed.

What is on screen, top to bottom:

* **Service**: whether a Binder is present and the `negotiate()` answer (contract version and compatibility, server version, execution mode,
  service backend policy, access level, grant mode and remaining time, held capabilities, file roots, number of supported operations).
* **Request access**: a checkbox for each of the 8 scoped capabilities and a roots field (one per line or comma separated). *Request access*
  asks the service; the approval prompt appears in ShizukuV. Legacy full access is deliberately not requestable here.
* **Call**: a preset spinner filled with the plan's test IDs, an operation spinner, a backend spinner (`any`, `adb`, `root`), an arguments box
  and a repeat count (1 to 50, all submitted at once for X2). Picking a preset only fills the form; nothing runs until you press **Run**. The
  log prints the plan's expected result before the real one so you can compare. **Cancel all** cancels every in-flight call (R1). **Clear log**
  empties the log.
* **Log**: time, operation, status, error code, message, service time, wall time, execution mode, short request id and a summary of the data.

Argument box syntax, one `key=value` per line. Values are strings unless prefixed: `#123` is an integer, `?true` and `?false` are booleans,
`@utf8:text`, `@hex:0aff` and `@fill:A:2048` are byte arrays (the last for size-limit tests, capped at 2 MiB). Inside a string, the literal
text `\u0000` becomes a NUL character. Strings by default matter: `settings.put value=1` must stay the string `"1"`.

Safety rules for the presets, enforced by `PresetsTest`: none passes `enabled=?false` to `packages.setEnabled` (protected-package probes use
`enabled=?true` or force-stop on a settings app, so a broken guard is harmless), none contains a destructive command, and the only delete
targets the harness's own file. A few presets still change real state (settings `window_animation_scale`, files in Download): the restore preset
is next to each of them.

Second signing key (test G6): re-sign the built APK with another key, then uninstall and install it, for example
`apksigner sign --ks other.keystore --out harness-other.apk harness-debug.apk`. No extra build configuration exists for this.

Known harness limits: it holds results only in the on-screen log (rotation or process death clears it, so screenshot or copy before leaving);
it does not retry; it does not implement a "hold a call open" control other than the long-running shell presets (R1, R4).

## 10. After a run

Add a dated section to [VERIFICATION.md](VERIFICATION.md) with device model, Android version, build hash, the result table (PASS, FAIL,
BLOCKED, NOT RUN) and links to evidence. File each failure as an issue with its test ID. Do not edit "NOT done" lines in `VERIFICATION.md`
until the corresponding test has actually passed on a device.
