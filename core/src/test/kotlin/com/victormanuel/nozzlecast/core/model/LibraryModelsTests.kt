package com.victormanuel.nozzlecast.core.model

import com.victormanuel.nozzlecast.core.network.BambuddyLibraryFolderDto
import com.victormanuel.nozzlecast.core.network.BambuddyProjectDto
import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryModelsTests {
    @Test
    fun foldersDecodeNestedChildrenAndFindWorksDeep() {
        val dto = NozzleCastJson.decodeFromString<List<BambuddyLibraryFolderDto>>(
            """[{"id":1,"name":"Root","file_count":2,"children":[{"id":2,"name":"Sub","parent_id":1,"is_external":true,"children":[{"id":3,"name":"Deep","parent_id":2}]}]}]""",
        )
        val tree = dto.map(LibraryFolder::map)
        assertEquals("Deep", LibraryFolder.find(3, tree)?.name)
        assertTrue(LibraryFolder.find(2, tree)!!.isExternal)
        assertNull(LibraryFolder.find(9, tree))
    }

    private fun file(name: String, type: String, seconds: Int? = null, printName: String? = null) =
        LibraryFile(1, null, name, type, 10, printName, seconds, null, null)

    @Test
    fun fileHelpers() {
        assertTrue(file("a.gcode.3mf", "gcode.3mf").isPrintable)
        assertTrue(file("a.3MF", "zip").isPrintable)
        assertFalse(file("a.stl", "stl").isPrintable)
        assertEquals("Benchy", file("x.3mf", "3mf", printName = "Benchy").displayName)
        assertEquals("2h 5m", file("x", "3mf", seconds = 7500).formattedDuration)
        assertEquals("1m", file("x", "3mf", seconds = 20).formattedDuration)
        assertNull(file("x", "3mf").formattedDuration)
    }

    @Test
    fun projectProgressPrefersTheServersPercentage() {
        val p = LibraryProject.map(BambuddyProjectDto(1, "P", status = "active", targetCount = 10, completedCount = 5, progressPercent = 140.0))
        assertEquals(1.0, p.effectiveProgress)
        val q = LibraryProject.map(BambuddyProjectDto(1, "P", status = "active", targetCount = 10, completedCount = 5))
        assertEquals(0.5, q.effectiveProgress)
        assertNull(LibraryProject.map(BambuddyProjectDto(1, "P", status = "active")).effectiveProgress)
    }
}
