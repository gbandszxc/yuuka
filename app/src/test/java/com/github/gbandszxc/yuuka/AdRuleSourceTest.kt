package com.github.gbandszxc.yuuka

import com.github.gbandszxc.yuuka.plugin.AdRuleSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AdRuleSourceTest {
    @Test
    fun onlyUnconditionalDomainBlocksAreImported() {
        assertEquals("ads.site.test", AdRuleSource.domain("127.0.0.1 ads.site.test # analytics"))
        assertEquals("ad.test", AdRuleSource.domain("||Ad.Test^"))
        listOf("@@||ad.test^", "||ad.test^\$third-party", "||site.test/ads", "site.test##.ad", "||*.test^").forEach {
            assertNull(AdRuleSource.domain(it))
        }
    }
}
