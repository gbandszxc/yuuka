package com.github.gbandszxc.yuuka.data

import com.github.gbandszxc.yuuka.data.crypto.PasswordVault
import com.github.gbandszxc.yuuka.data.crypto.SealedVault
import com.github.gbandszxc.yuuka.data.crypto.SiteLogin
import com.github.gbandszxc.yuuka.data.crypto.loginOrigin
import com.github.gbandszxc.yuuka.data.crypto.manualLoginOrigin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull

class PasswordVaultTest {
    @Test
    fun restoreRequiresMasterAndAuthenticatesAccountAndMode() {
        val salt = SealedVault.newSalt()
        val key = SealedVault.derive("中文 master password", salt)
        val original = PasswordVault().update(SiteLogin("https://example.org", "alice", "top secret"))
        val file = SealedVault.seal("default", salt, key, original).encode()
        assertFalse(file.contains("top secret") || file.contains("alice") || file.contains("example.org"))
        val restored = SealedVault.decode(file)
        val newKey = SealedVault.derive("中文 master password", restored.salt)
        assertEquals(original.encode(), restored.open("default", newKey).encode())
        assertFails { restored.open("default", ByteArray(32)) }
        assertFails { restored.open("other", key) }
        assertFails { SealedVault.decode(file.replace("true", "false")).open("default", key) }
    }

    @Test
    fun mergeKeepsIndependentEditsAndDoesNotReviveRemovedPasswordsOrOldSelection() {
        val first = SiteLogin("https://a.test", "alice", "first")
        val second = SiteLogin("https://b.test", "bob", "second")
        val shared = PasswordVault().update(first).update(second)
        val left = shared.update(first.delete()).select(false)
        val right = shared.update(second.edit("bob", "changed"))
        val merged = left.merge(right)
        assertEquals("changed", merged.logins.single().password)
        assertFalse(merged.enabled)
        assertEquals(merged.encode(), right.merge(left).merge(shared).encode())
    }

    @Test
    fun manualPasswordsShareWebOriginsAndCannotOverwriteAnotherAccount() {
        assertEquals("https://example.org", manualLoginOrigin(" Example.org/login "))
        assertEquals("https://example.org:8443", manualLoginOrigin("https://example.org:8443/login?q=1"))
        assertNull(manualLoginOrigin("http://example.org"))
        assertNull(manualLoginOrigin("alice@example.org"))
        assertNull(manualLoginOrigin("file:///login"))
        val alice = SiteLogin("https://example.org", "alice", "first")
        val bob = SiteLogin(alice.origin, "bob", "second")
        val vault = PasswordVault().update(alice).update(bob)
        assertFails { vault.update(SiteLogin(alice.origin, "alice", "other")) }
        assertFails { vault.update(bob.edit("alice", "other")) }
        assertEquals(1, vault.update(alice.delete()).logins.size)
    }

    @Test
    fun credentialsAreScopedToExactHttpsOrigin() {
        assertEquals("https://a.test", loginOrigin("https://A.test:443/login?from=home"))
        assertEquals("https://a.test:8443", loginOrigin("https://a.test:8443/"))
        assertNull(loginOrigin("http://a.test"))
        assertNull(loginOrigin("https://a.test@evil.test"))
        assertNull(loginOrigin("file:///login"))
    }
}
