package ai.victorious.bridge.harness

import ai.victorious.bridge.core.BackendRequirement
import ai.victorious.bridge.core.Operation

/**
 * One-tap fills for the call box, labelled with the test IDs of docs/DEVICE-TEST-PLAN.md.
 * A preset only fills the form; nothing runs until the tester presses Run.
 *
 * SAFETY RULE: several presets deliberately probe protections (protected packages, read-only settings).
 * If a protection is broken, pressing Run must still not hurt the device, so no preset ever passes
 * `enabled=?false` to `packages.setEnabled` and none changes a setting to a value that would lock the
 * tester out. `PresetsTest` enforces this.
 */
data class Preset(
    val label: String,
    val operation: Operation,
    val args: String = "",
    val backend: BackendRequirement = BackendRequirement.ANY,
    /** What the plan expects, shown in the log so a tester can compare without opening the plan. */
    val expect: String = "",
)

object Presets {
    private const val ROOT = "/storage/emulated/0/Download"

    val all: List<Preset> = listOf(
        Preset("G1 diagnostics.read", Operation.DIAGNOSTICS, expect = "ok with diagnostics.read; DENIED after the grant ended"),

        Preset("F1 files.list approved root", Operation.FILES_LIST, "path=$ROOT", expect = "ok (needs the Download root approved)"),
        Preset("F1 files.write", Operation.FILES_WRITE, "path=$ROOT/shizukuv-harness.txt\ndata=@utf8:hello from the harness\ntruncate=?true", expect = "ok with files.write"),
        Preset("F1 files.read", Operation.FILES_READ, "path=$ROOT/shizukuv-harness.txt\noffset=#0\nlength=#64", expect = "ok, returns the bytes written above"),
        Preset("F1 files.mkdir", Operation.FILES_MKDIR, "path=$ROOT/shizukuv-harness-dir", expect = "ok with files.write"),
        Preset("F1 files.delete file", Operation.FILES_DELETE, "path=$ROOT/shizukuv-harness.txt", expect = "ok with files.write"),
        Preset("F2 other app's data", Operation.FILES_LIST, "path=/data/data", expect = "PATH_OUT_OF_SCOPE (never NOT_FOUND)"),
        Preset("F2 /proc", Operation.FILES_LIST, "path=/proc/self", expect = "PATH_OUT_OF_SCOPE"),
        Preset("F2 /system", Operation.FILES_STAT, "path=/system/bin", expect = "PATH_OUT_OF_SCOPE"),
        Preset("F2 dot-dot escape", Operation.FILES_LIST, "path=$ROOT/../Android", expect = "PATH_OUT_OF_SCOPE or INVALID_ARGUMENT"),
        Preset("F2 relative path", Operation.FILES_LIST, "path=Download", expect = "INVALID_ARGUMENT or PATH_OUT_OF_SCOPE"),
        Preset("F2 NUL in path", Operation.FILES_STAT, "path=$ROOT/a\\u0000b", expect = "INVALID_ARGUMENT or PATH_OUT_OF_SCOPE"),
        Preset("F3 symlink leaf", Operation.FILES_READ, "path=$ROOT/link-out\noffset=#0\nlength=#16", expect = "refused; create it first: adb shell ln -s /data/local/tmp $ROOT/link-out"),
        Preset("F4 oversize write", Operation.FILES_WRITE, "path=$ROOT/shizukuv-big.bin\ndata=@fill:A:2097152", expect = "TOO_LARGE if above the service chunk limit"),

        Preset("T1 settings.list", Operation.SETTINGS_LIST, expect = "ok, the allow-list"),
        Preset("T1 get animation scale", Operation.SETTINGS_GET, "namespace=global\nkey=window_animation_scale", expect = "ok"),
        Preset("T1 put animation 0.5", Operation.SETTINGS_PUT, "namespace=global\nkey=window_animation_scale\nvalue=0.5", expect = "ok with settings.write; value changes"),
        Preset("T1 restore animation 1.0", Operation.SETTINGS_PUT, "namespace=global\nkey=window_animation_scale\nvalue=1.0", expect = "ok; restores the value"),
        Preset("T2 write read-only key", Operation.SETTINGS_PUT, "namespace=global\nkey=adb_enabled\nvalue=0", expect = "UNSUPPORTED_OPERATION"),
        Preset("T2 write unlisted key", Operation.SETTINGS_PUT, "namespace=global\nkey=not_a_real_key\nvalue=1", expect = "UNSUPPORTED_OPERATION"),
        Preset("T3 brightness 999", Operation.SETTINGS_PUT, "namespace=system\nkey=screen_brightness\nvalue=999", expect = "INVALID_ARGUMENT, nothing changes"),
        Preset("T3 font scale 5", Operation.SETTINGS_PUT, "namespace=system\nkey=font_scale\nvalue=5", expect = "INVALID_ARGUMENT, nothing changes"),
        Preset("T3 metacharacter value", Operation.SETTINGS_PUT, "namespace=global\nkey=window_animation_scale\nvalue=1;id", expect = "INVALID_ARGUMENT; nothing runs"),

        Preset("P1 packages.list user", Operation.PACKAGES_LIST, "filter=user\nuser=#0", expect = "ok with packages.read"),
        Preset("P1 packages.info", Operation.PACKAGES_INFO, "package=com.android.settings", expect = "ok"),
        Preset("P3 setEnabled protected (no-op)", Operation.PACKAGES_SET_ENABLED, "package=com.android.settings\nenabled=?true", expect = "DENIED (protected). enabled=true so a broken guard is harmless"),
        Preset("P3 forceStop protected", Operation.PACKAGES_FORCE_STOP, "package=com.android.settings", expect = "DENIED (protected). Harmless if the guard is broken"),
        Preset("P3 setEnabled the manager (no-op)", Operation.PACKAGES_SET_ENABLED, "package=com.victorious.shizukuv\nenabled=?true", expect = "DENIED (protected)"),

        Preset("B1 backend root", Operation.DIAGNOSTICS, backend = BackendRequirement.ROOT_ONLY, expect = "BACKEND_POLICY on an ADB-mode service; check that no su was run"),
        Preset("B1 backend adb", Operation.DIAGNOSTICS, backend = BackendRequirement.SHELL_ONLY, expect = "BACKEND_POLICY on a root-mode service"),

        Preset("X1 shell id", Operation.SHELL_EXEC, "command=id\ntimeout_ms=#5000", expect = "ok with shell.exec; uid 2000 (adb) or 0 (root)"),
        Preset("X1 shell timeout", Operation.SHELL_EXEC, "command=sleep 5\ntimeout_ms=#1000", expect = "TIMEOUT, process gone afterwards"),
        Preset("R1 long shell (revoke me)", Operation.SHELL_EXEC, "command=sleep 55\ntimeout_ms=#60000", expect = "revoke in the manager while it runs: CANCELLED/REVOKED and the process killed"),
        Preset("R4 detached process", Operation.SHELL_EXEC, "command=nohup sleep 600 >/dev/null 2>&1 &\ntimeout_ms=#5000", expect = "may survive revocation (documented limit); record what you see"),
        Preset("H2 secret in command", Operation.SHELL_EXEC, "command=echo SECRET123\ntimeout_ms=#5000", expect = "SECRET123 must not appear in Activity or the export"),
    )
}
