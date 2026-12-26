package com.github.gbandszxc.yuuka.browser

internal enum class TabResidency { Active, Hot, Warm, Sleeping }

internal class TabMemoryPolicy(val capacity: Int) {
    val hotCount = minOf(3, (capacity - 1).coerceAtLeast(0))
    private val attachedLimit = minOf(capacity, 8)

    fun pagesToDetach(oldestFirst: Collection<String>, activeId: String?): List<String> {
        val inactive = oldestFirst.filterNot { it == activeId }
        val keep = attachedLimit - (oldestFirst.size - inactive.size)
        return inactive.dropLast(keep.coerceAtLeast(0))
    }

    fun plan(oldestFirst: Collection<String>, activeId: String?, limit: Int = capacity): Map<String, TabResidency> {
        val slots = limit - if (activeId != null && activeId in oldestFirst) 1 else 0
        var rank = 0
        return oldestFirst.toList().asReversed().associateWith { id ->
            if (id == activeId) return@associateWith TabResidency.Active
            rank++
            when {
                rank > slots -> TabResidency.Sleeping
                rank <= hotCount -> TabResidency.Hot
                else -> TabResidency.Warm
            }
        }
    }

    companion object {
        fun capacityFor(ramBytes: Long, lowRam: Boolean): Int = when {
            lowRam -> 3
            ramBytes >= 16_000_000_000L -> 16
            ramBytes >= 12_000_000_000L -> 12
            ramBytes >= 8_000_000_000L -> 8
            ramBytes >= 6_000_000_000L -> 5
            else -> 3
        }
    }
}
