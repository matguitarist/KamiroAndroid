package io.github.matguitarist.kamiro.model

/** What takes room in a folder. [item] is null for what the phone's apps and Android keep for themselves. */
data class UsagePart(val item: FileItem?, val bytes: Long, val share: Float)

object Usage {
    /**
     * [items] by the room they take, the biggest first; empty ones are left out. With [used], what's in use on the whole
     * storage, one more part says what no app may look into, so the parts always add up.
     */
    fun parts(items: List<FileItem>, sizes: Map<String, Long>, used: Long? = null): List<UsagePart> {
        val seen = items.map { it to if (it.isFolder) sizes[it.path] ?: 0 else it.size }.filter { it.second > 0 }
        val sum = seen.sumOf { it.second }
        val total = maxOf(sum, used ?: 0)
        val rest = if (total > sum) listOf(null to total - sum) else emptyList()
        return (seen + rest).sortedByDescending { it.second }.map { (item, bytes) -> UsagePart(item, bytes, bytes.toFloat() / total) }
    }
}
