package dev.shizzi

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FreeMediaTest {
    @Test fun visitorSeesOnlyExplicitlyPublicFolders() {
        val old = MediaFolderConfig("old", "Films", MediaKind.FILMS, "content://test/old")
        val shared = old.copy(id = "shared", publicAccess = true)
        val restricted = shared.copy(id = "restricted", allowedAccounts = setOf("1001"))
        val folders = listOf(old, shared, restricted, shared.copy(id = "off", enabled = false),
            shared.copy(id = "empty", treeUri = null))
        val snapshot = MediaFolderStore.decodeSnapshot(MediaFolderStore.encodeSnapshot(folders))
        assertEquals(listOf(shared), MediaFolderStore.visibleFromSnapshot(snapshot, null))
        for (id in listOf("old", "restricted", "off", "empty", "", "missing")) {
            assertFalse(MediaFolderStore.canAccessSnapshot(snapshot, id, null))
        }
        assertTrue(MediaFolderStore.canAccessSnapshot(snapshot, "shared", null))
        assertTrue(MediaFolderStore.canAccessSnapshot(snapshot, "old", "1002"))
        assertTrue(MediaFolderStore.canAccessSnapshot(snapshot, "restricted", "1001"))
        assertFalse(MediaFolderStore.canAccessSnapshot(snapshot, "restricted", "1002"))
    }

    @Test fun freeMediaRequiresBothToggles() {
        val state = CybercafeState()
        assertFalse(JSONObject(state.toPortalConfigJson(mediaEnabled = true)).getBoolean("freeMedia"))
        assertFalse(JSONObject(state.toPortalConfigJson(freeMedia = true)).getBoolean("freeMedia"))
        assertTrue(JSONObject(state.toPortalConfigJson(mediaEnabled = true, freeMedia = true)).getBoolean("freeMedia"))
    }
}
