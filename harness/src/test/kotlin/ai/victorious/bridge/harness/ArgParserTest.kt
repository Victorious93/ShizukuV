package ai.victorious.bridge.harness

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Victorious Framework harness: the argument box must produce exactly the types the service expects. */
class ArgParserTest {
    private fun ok(text: String): Map<String, Any> {
        val r = ArgParser.parse(text)
        assertTrue("expected Ok but was $r", r is ArgParser.Result.Ok)
        return (r as ArgParser.Result.Ok).args
    }

    private fun isError(text: String) = ArgParser.parse(text) is ArgParser.Result.Error

    @Test fun `strings are the default so a numeric looking value stays a string`() {
        assertEquals("1", ok("value=1")["value"])
    }

    @Test fun `hash prefix is a Long and question mark is a Boolean`() {
        val a = ok("n=#123\nflag=?true\nother=?false")
        assertEquals(123L, a["n"])
        assertEquals(true, a["flag"])
        assertEquals(false, a["other"])
    }

    @Test fun `byte prefixes`() {
        val a = ok("a=@utf8:hi\nb=@hex:0aFF\nc=@fill:A:4")
        assertArrayEquals("hi".toByteArray(), a["a"] as ByteArray)
        assertArrayEquals(byteArrayOf(0x0a, 0xff.toByte()), a["b"] as ByteArray)
        assertArrayEquals(byteArrayOf(65, 65, 65, 65), a["c"] as ByteArray)
    }

    @Test fun `literal backslash u0000 becomes a NUL in strings`() {
        assertEquals("a\u0000b", ok("path=a\\u0000b")["path"])
    }

    @Test fun `value may contain equals signs and keeps inner spaces`() {
        assertEquals("a=b c", ok("command=a=b c")["command"])
    }

    @Test fun `blank lines are ignored and a later duplicate wins`() {
        val a = ok("\nx=1\n\r\n  \nx=2\n")
        assertEquals(1, a.size)
        assertEquals("2", a["x"])
    }

    @Test fun `empty text is an empty map`() {
        assertTrue(ok("").isEmpty())
    }

    @Test fun `malformed lines are rejected`() {
        assertTrue(isError("novalue"))
        assertTrue(isError("=x"))
        assertTrue(isError("bad key=x"))
        assertTrue(isError("n=#abc"))
        assertTrue(isError("f=?maybe"))
        assertTrue(isError("h=@hex:abc"))
        assertTrue(isError("h=@hex:zz"))
        assertTrue(isError("f=@fill:AB:4"))
        assertTrue(isError("f=@fill:A:x"))
        assertTrue(isError("f=@fill:A:-1"))
    }

    @Test fun `fill is capped at the SDK limit`() {
        assertEquals(ArgParser.MAX_FILL_BYTES, (ok("f=@fill:A:${ArgParser.MAX_FILL_BYTES}")["f"] as ByteArray).size)
        assertTrue(isError("f=@fill:A:${ArgParser.MAX_FILL_BYTES + 1}"))
    }

    @Test fun `error message names the line`() {
        val e = ArgParser.parse("ok=1\nbroken") as ArgParser.Result.Error
        assertTrue(e.message, e.message.startsWith("line 2"))
    }

    @Test fun `roots split on newlines and commas and drop blanks`() {
        assertEquals(listOf("/a", "/b", "/c"), ArgParser.parseRoots(" /a,/b \n\n /c ,"))
        assertTrue(ArgParser.parseRoots("  \n , ").isEmpty())
    }
}
