package io.github.mangi.eta.agent.terminal.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenCodeProtocolTest {

    @Test
    fun panelUrlReadsTheLastListeningLine() {
        val log = """
            server listening on http://127.0.0.1:41001
            server password first-secret
            server listening on http://127.0.0.1:41002
            server password second-secret
        """.trimIndent()

        assertEquals("http://127.0.0.1:41002", OpenCodeProtocol.panelUrl(log))
        assertEquals("second-secret", OpenCodeProtocol.panelPassword(log))
    }

    @Test
    fun panelUrlIgnoresOtherOutput() {
        assertNull(OpenCodeProtocol.panelUrl("cli starting\nno listener yet\n"))
        assertNull(OpenCodeProtocol.panelPassword("server listening on http://127.0.0.1:41001"))
    }

    @Test
    fun pairingEntryTrimsTrailingSlashAndKeepsCode() {
        assertEquals(
            "http://127.0.0.1:41001/auth/connect/abc123",
            OpenCodeProtocol.pairingEntry("http://127.0.0.1:41001/", "abc123"),
        )
        assertEquals(
            "http://127.0.0.1:41001/api/pair",
            OpenCodeProtocol.pairRequestUrl("http://127.0.0.1:41001"),
        )
    }

    @Test
    fun pairCodeReadsCodeFieldOnly() {
        assertEquals(
            "9Xk2",
            OpenCodeProtocol.pairCode("""{"code":"9Xk2","expires_in":300}"""),
        )
        assertNull(OpenCodeProtocol.pairCode("""{"message":"Authentication required"}"""))
    }
}
