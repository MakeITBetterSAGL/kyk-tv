package app.kyktv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.AEADBadTagException

class DevicePairingTest {
    @Test
    fun parsesLocalCodesAndRejectsExternalDestinations() {
        val code = PairingAddress.create(PairingMode.SETTINGS, "192.168.1.10", 24000).encode()
        val parsed = PairingAddress.parse(code)
        assertEquals(PairingMode.SETTINGS, parsed.mode)
        assertEquals("192.168.1.10", parsed.host)
        assertEquals(code, parsed.encode())
        assertThrows(IllegalArgumentException::class.java) {
            PairingAddress.parse(code.replace("192.168.1.10", "203.0.113.10"))
        }
    }

    @Test
    fun modifiedPayloadFailsAuthenticationBeforeJsonParsing() {
        val address = PairingAddress.create(PairingMode.PROVIDER, "10.0.0.2", 24000)
        val encrypted = address.encrypt("{}")
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { address.decrypt(encrypted) }
    }
}
