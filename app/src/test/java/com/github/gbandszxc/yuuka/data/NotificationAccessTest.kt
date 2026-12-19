package com.github.gbandszxc.yuuka.data

import com.github.gbandszxc.yuuka.data.repository.NotificationAccess
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationAccessTest {
    @Test
    fun grantsAreAccountSpecificAndRequireAnExactTopLevelHttpsOriginOrScriptId() {
        val site = "https://example.org"
        val access = NotificationAccess("a", setOf(site, "http://example.org", NotificationAccess.script("one")))
        assertFalse(access.allowsScript("a", "one"))
        assertFalse(access.allowsPage("a", site, site, true))
        val enabled = access.copy(grants = access.grants + NotificationAccess.SCRIPTS + NotificationAccess.WEB)
        assertTrue(enabled.allowsScript("a", "one"))
        assertFalse(enabled.allowsScript("a", "two"))
        assertFalse(enabled.allowsScript("b", "one"))
        assertTrue(enabled.allowsPage("a", "$site:443/path?param=1", site, true))
        assertFalse(enabled.allowsPage("b", site, site, true))
        assertFalse(enabled.allowsPage("a", site, site, false))
        for (other in listOf("http://example.org", "$site:8443", "https://sub.example.org", "$site.invalid")) {
            assertFalse(enabled.allowsPage("a", other, site, true))
            assertFalse(enabled.allowsPage("a", other, other, true))
        }
    }
}
