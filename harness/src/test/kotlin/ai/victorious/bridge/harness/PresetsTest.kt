package ai.victorious.bridge.harness

import ai.victorious.bridge.core.Operation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Victorious Framework harness: presets must parse and must never be able to hurt the device if a guard is broken. */
class PresetsTest {
    @Test fun `labels are unique and non blank`() {
        val labels = Presets.all.map { it.label }
        assertTrue(labels.none { it.isBlank() })
        assertEquals(labels.size, labels.toSet().size)
    }

    @Test fun `every preset argument box parses`() {
        for (p in Presets.all) {
            val r = ArgParser.parse(p.args)
            assertTrue("${p.label}: $r", r is ArgParser.Result.Ok)
        }
    }

    @Test fun `every preset explains what to expect`() {
        for (p in Presets.all) assertTrue("${p.label} has no expectation", p.expect.isNotBlank())
    }

    @Test fun `no preset ever disables a package`() {
        for (p in Presets.all.filter { it.operation == Operation.PACKAGES_SET_ENABLED }) {
            val args = (ArgParser.parse(p.args) as ArgParser.Result.Ok).args
            assertEquals("${p.label} must pass enabled=?true", true, args["enabled"])
        }
    }

    @Test fun `no preset targets a destructive path or command`() {
        val forbidden = listOf("rm ", "reboot", "factory", "wipe", "mkfs", "dd if=", "pm uninstall", "pm clear")
        for (p in Presets.all) {
            val text = p.args.lowercase()
            assertFalse("${p.label} looks destructive", forbidden.any { text.contains(it) })
            if (p.operation == Operation.FILES_DELETE) {
                assertTrue("${p.label} must only delete the harness's own file", p.args.contains("shizukuv-harness"))
            }
        }
    }

    @Test fun `the plan's key ids are all present`() {
        val labels = Presets.all.map { it.label }
        for (id in listOf("G1", "F1", "F2", "F3", "F4", "T1", "T2", "T3", "P1", "P3", "B1", "X1", "R1", "R4", "H2")) {
            assertTrue("no preset for $id", labels.any { it.startsWith(id) })
        }
    }
}
