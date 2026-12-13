package dev.shizzi

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PortableBackupTest {
    @Test fun encryptedRoundTripAndTamperDetection() {
        val store = CybercafeStore(MemoryPreferences())
        assertTrue(store.createAccount("1001", "4280", "客户", 1000L).success)
        assertTrue(store.setRemoteAdmin(true, "admin", "test-pass-01").success)
        val html = "<html>Bienvenue\r\n欢迎您</html>"
        store.setPortalCustomization("Shizzi", "Bonjour 你好", html)
        val offer = store.state.value.offers.values.first { it.kind == VoucherKind.DATA }
        assertTrue(store.issueCouponForAccount("1001", offer.id, 1001L).success)
        val state = store.state.value
        val password = "une clé locale 2026".toCharArray()
        val raw = JSONObject(encodeCybercafeState(state))
        val bytes = BackupFormat.seal(raw, password)
        assertFalse(bytes.toString(Charsets.UTF_8).contains(html))
        val restored = BackupFormat.validateState(BackupFormat.open(bytes.inputStream(), password))
        val prefs = MemoryPreferences()
        CybercafeStore(prefs).restorePortable(restored)
        assertEquals(state, CybercafeStore(prefs).state.value)
        assertNotNull(CybercafeStore(prefs).authenticate("1001", "4280"))
        assertThrows(Exception::class.java) { BackupFormat.open(bytes.inputStream(), "wrong-key-2026".toCharArray()) }
        bytes[40] = (bytes[40].toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { BackupFormat.open(bytes.inputStream(), password) }
        val accounts = raw.getJSONArray("accounts")
        accounts.put(accounts.getJSONObject(0))
        assertThrows(IllegalArgumentException::class.java) { BackupFormat.validateState(raw) }
    }
}
