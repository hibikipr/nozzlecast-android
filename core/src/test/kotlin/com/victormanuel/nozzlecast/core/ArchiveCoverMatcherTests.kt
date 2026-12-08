package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.ArchiveCoverCandidate
import com.victormanuel.nozzlecast.core.model.ArchiveCoverMatcher
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ArchiveCoverMatcherTests {
    private val archives = listOf(
        ArchiveCoverCandidate(9, "bracket_v2.gcode", true),
        ArchiveCoverCandidate(8, "benchy.gcode", false),
        ArchiveCoverCandidate(7, "benchy.gcode", true),
    )

    @Test
    fun `a running job matches its own file ignoring suffix and path`() {
        assertEquals(9, ArchiveCoverMatcher.pick(archives, "bracket_v2"))
        assertEquals(9, ArchiveCoverMatcher.pick(archives, "prints/Bracket_V2.gcode"))
        assertEquals(7, ArchiveCoverMatcher.pick(archives, "benchy.gcode.3mf"))
    }

    @Test
    fun `a running job with no matching archive gets no cover`() {
        assertNull(ArchiveCoverMatcher.pick(archives, "something_else"))
    }

    @Test
    fun `an idle printer gets its last print that has a thumbnail`() {
        assertEquals(9, ArchiveCoverMatcher.pick(archives, null))
        assertEquals(9, ArchiveCoverMatcher.pick(archives, "  "))
        assertNull(ArchiveCoverMatcher.pick(emptyList(), null))
        assertNull(ArchiveCoverMatcher.pick(listOf(ArchiveCoverCandidate(1, "x", false)), null))
    }
}
