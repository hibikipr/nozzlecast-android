package com.victormanuel.nozzlecast.core.model

import com.victormanuel.nozzlecast.core.network.BambuddyLocationDto

/** One node of Bambuddy's nested storage locations (1.4.2+), already in tree order. */
data class StorageLocation(
    val id: Int,
    val name: String,
    val parentId: Int?,
    /** `Garage / Rack 1 / Shelf 2`. */
    val fullPath: String,
    val depth: Int,
    val spoolCount: Int?,
    val maxSpools: Int?,
)

/** Tree order, full paths and descendant filtering for nested storage locations. */
object StorageLocationHierarchy {
    private val naturalOrder = Comparator<BambuddyLocationDto> { a, b ->
        compareNatural(a.name, b.name)
    }

    fun build(dtos: List<BambuddyLocationDto>): List<StorageLocation> {
        val byId = dtos.associateBy { it.id }
        fun parentOf(dto: BambuddyLocationDto): Int? = dto.parentId?.takeIf { it in byId }
        val children = dtos.groupBy { parentOf(it) }.mapValues { (_, v) -> v.sortedWith(naturalOrder) }

        fun pathOf(dto: BambuddyLocationDto): String {
            dto.path?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            val parts = mutableListOf<String>()
            val seen = mutableSetOf<Int>()
            var current: BambuddyLocationDto? = dto
            while (current != null && seen.add(current.id)) {
                parts += current.name
                current = current.parentId?.let { byId[it] }
            }
            return parts.reversed().joinToString(" / ")
        }

        val ordered = mutableListOf<StorageLocation>()
        val visited = mutableSetOf<Int>()
        fun node(dto: BambuddyLocationDto, depth: Int) = StorageLocation(
            id = dto.id, name = dto.name, parentId = parentOf(dto), fullPath = pathOf(dto),
            depth = depth, spoolCount = dto.spoolCount, maxSpools = dto.maxSpools,
        )

        fun walk(parent: Int?, depth: Int) {
            for (dto in children[parent].orEmpty()) {
                if (!visited.add(dto.id)) continue
                ordered += node(dto, depth)
                walk(dto.id, depth + 1)
            }
        }
        walk(null, 0)
        // Disconnected cycles: never drop a location.
        for (dto in dtos.sortedWith(naturalOrder)) {
            if (visited.add(dto.id)) ordered += node(dto, 0)
        }
        return ordered
    }

    fun descendantIds(rootId: Int, locations: List<StorageLocation>): Set<Int> {
        val children = locations.filter { it.parentId != null }.groupBy { it.parentId!! }
        val result = mutableSetOf<Int>()
        val stack = ArrayDeque(listOf(rootId))
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (!result.add(current)) continue
            children[current]?.forEach { stack.add(it.id) }
        }
        return result
    }

    fun spoolIsIn(spool: Spool, rootId: Int, locations: List<StorageLocation>): Boolean {
        val valid = descendantIds(rootId, locations)
        spool.storageLocationId?.let { return it in valid }
        // Spoolman-style free text where no location id could be mapped.
        val raw = (spool.location as? SpoolLocation.Storage)?.name?.trim() ?: return false
        val target = locations.firstOrNull { it.id == rootId } ?: return false
        return raw == target.fullPath || raw.startsWith(target.fullPath + " / ")
    }

    /** Compares digit runs by value so "Shelf 2" sorts before "Shelf 10". */
    private fun compareNatural(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isDigit() && b[j].isDigit()) {
                var ie = i; while (ie < a.length && a[ie].isDigit()) ie++
                var je = j; while (je < b.length && b[je].isDigit()) je++
                val na = a.substring(i, ie).trimStart('0')
                val nb = b.substring(j, je).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
                i = ie; j = je
            } else {
                val c = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                if (c != 0) return c
                i++; j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}
