package com.github.gbandszxc.yuuka.data

import com.github.gbandszxc.yuuka.data.crypto.PasswordVault
import com.github.gbandszxc.yuuka.data.crypto.SealedVault
import com.github.gbandszxc.yuuka.data.crypto.SiteLogin
import com.github.gbandszxc.yuuka.data.crypto.loginOrigin
import com.github.gbandszxc.yuuka.data.crypto.lanLoginOrigin
import com.github.gbandszxc.yuuka.data.crypto.lanPermission
import com.github.gbandszxc.yuuka.data.crypto.displayLoginOrigin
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
    fun lanPasswordsRequireAnExplicitPrivateIpAndMatchOnlyTheGrantedOrigin() {
        val origin = "http://192.168.31.233:8096"
        val granted = setOf(origin)
        assertEquals(origin, lanLoginOrigin("192.168.31.233:8096"))
        assertEquals(origin, loginOrigin("$origin/web/index.html#!/login", granted))
        assertEquals(origin, manualLoginOrigin("192.168.31.233:8096", granted))
        assertNull(loginOrigin(origin))
        assertNull(manualLoginOrigin("192.168.31.233:8096"))
        assertNull(loginOrigin("http://192.168.31.233:8097", granted))
        assertNull(loginOrigin("http://192.168.31.232:8096", granted))
        assertNull(loginOrigin("http://192.168.31.233:8096@192.168.31.234", granted))
        assertEquals("https://192.168.31.233:8096", loginOrigin("https://192.168.31.233:8096", granted))
        for (ip in listOf("10.0.0.1", "172.16.0.1", "172.31.255.254", "192.168.1.1")) {
            assertEquals("http://$ip:80", displayLoginOrigin(checkNotNull(lanLoginOrigin("$ip:80"))))
        }
        for (address in listOf("192.168.1.1", "172.15.1.1:80", "172.32.1.1:80", "8.8.8.8:80",
            "192.168.0.1.example.org:80", "10.0.0.1:65536", "10.0.0.1:0", "10.0.0.01:80", "10.0.0.1:80/web",
            "10.0.0.1:80@external.test:80", "https://10.0.0.1:80", "localhost:8080", "10.0.0.256:80")) {
            assertNull(lanLoginOrigin(address), address)
        }
        val backup = PasswordVault().update(SiteLogin(origin, "user", "secret")).encode()
        assertNull(loginOrigin(PasswordVault.decode(backup).logins.single().origin))
    }

    @Test
    fun oneIpGrantKeepsTheSameUsernameIsolatedAcrossPortsAfterSync() {
        val video = "http://192.168.1.5:8096"
        val torrent = "http://192.168.1.5:8080"
        val allowed = setOf(checkNotNull(lanPermission("192.168.1.5")))
        assertEquals(video, manualLoginOrigin("192.168.1.5:8096", allowed))
        assertEquals("http://192.168.1.5", loginOrigin("http://192.168.1.5:80/", allowed))
        assertNull(loginOrigin("http://192.168.1.50:8096", allowed))
        assertNull(loginOrigin("http://192.168.1.5.example.org:8096", allowed))
        assertNull(lanPermission("192.168.1.*"))
        assertNull(lanPermission("192.168.1.5/24"))
        assertNull(lanPermission("8.8.8.8"))
        assertNull(lanPermission("192.168.1.05"))
        assertNull(lanPermission("10.+1.1.1"))
        assertEquals(video, lanPermission("192.168.1.5:8096"))
        val first = SiteLogin(video, "same-user", "video-password")
        val second = SiteLogin(torrent, "same-user", "torrent-password")
        val vault = PasswordVault().update(first).update(second)
        val restored = PasswordVault.decode(vault.encode()).merge(vault.update(first.edit(first.username, "new-video")))
        val videoLogin = restored.loginsForOrigin(checkNotNull(loginOrigin("$video/web/", allowed))).single()
        val torrentLogin = restored.loginsForOrigin(checkNotNull(loginOrigin("$torrent/", allowed))).single()
        assertEquals("new-video", videoLogin.password)
        assertEquals("torrent-password", torrentLogin.password)
        assertEquals(emptyList(), restored.loginsForOrigin("https://192.168.1.5:8096"))
        assertEquals(listOf(second.id), restored.update(videoLogin.delete()).logins.map { it.id })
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
