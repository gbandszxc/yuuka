package com.github.gbandszxc.yuuka.browser

import com.github.gbandszxc.yuuka.data.crypto.PasswordVault
import com.github.gbandszxc.yuuka.data.crypto.SiteLogin
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LoginFrameTest {
    @Test
    fun relatedHttpsFramesKeepTheirOwnLoginsWithoutTrustingOtherSitesOrPorts() {
        val page = "https://mail.163.com"
        val frame = "https://dl.reg.163.com"
        assertTrue(permitsLoginFrame(page, frame))
        assertTrue(permitsLoginFrame(page, page))
        assertFalse(permitsLoginFrame(page, "$frame:8443"))
        assertFalse(permitsLoginFrame(page, "http://dl.reg.163.com"))
        assertFalse(permitsLoginFrame("http://mail.163.com", frame))
        assertFalse(permitsLoginFrame(page, "https://dl.reg.163.com.example.com"))
        assertFalse(permitsLoginFrame("https://a.github.io", "https://b.github.io"))
        assertFalse(permitsLoginFrame("https://10.0.0.1", "https://10.0.0.2"))
        val vault = PasswordVault().update(SiteLogin(frame, "user", "secret"))
        assertTrue(vault.loginsForOrigin(page).isEmpty())
        assertTrue(vault.loginsForOrigin(frame).size == 1)
    }
}
