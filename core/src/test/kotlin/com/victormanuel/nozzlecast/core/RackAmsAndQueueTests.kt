package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.AMSTray
import com.victormanuel.nozzlecast.core.model.AMSUnit
import com.victormanuel.nozzlecast.core.model.Printer
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.model.QueuedPrint
import com.victormanuel.nozzlecast.core.model.RackAMS
import com.victormanuel.nozzlecast.core.model.TemperatureReading
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RackAmsAndQueueTests {
    private fun tray(unit: Int, slot: Int, type: Int? = null): AMSTray =
        AMSTray(amsIndex = unit, trayIndex = slot, spoolId = null, amsType = type)

    @Test
    fun `AMS 3P slots are numbered from 37`() {
        val ids = (0 until 7).map { tray(33, it, type = 7).globalId() }
        assertEquals(listOf(37, 38, 39, 40, 41, 42, 43), ids)
    }

    @Test
    fun `AMS 3H slots are numbered from 28`() {
        val ids = (0 until 9).map { tray(32, it, type = 6).globalId() }
        assertEquals((28..36).toList(), ids)
    }

    @Test
    fun `rack kind falls back to unit id without amsType`() {
        assertEquals(39, tray(33, 2).globalId())
        assertEquals(28, tray(32, 0).globalId())
        assertEquals(RackAMS.AMS_3P, RackAMS.of(unitId = 33, amsType = null))
        assertEquals(RackAMS.AMS_3H, RackAMS.of(unitId = 32, amsType = null))
    }

    @Test
    fun `amsType overrides unit id`() {
        assertNull(RackAMS.of(unitId = 33, amsType = 1))
        assertEquals(RackAMS.AMS_3P, RackAMS.of(unitId = 5, amsType = 7))
        assertEquals(RackAMS.AMS_3H, RackAMS.of(unitId = 5, amsType = 6))
    }

    @Test
    fun `regular and high-temp units keep their numbering`() {
        assertEquals(0, tray(0, 0, type = 1).globalId())
        assertEquals(11, tray(2, 3, type = 1).globalId())
        assertEquals(129, tray(129, 0, type = 4).globalId())
        assertEquals(25, tray(6, 1, type = 5).globalId()) // AMS Lite stored as unit 6
    }

    @Test
    fun `external inputs use Bambuddy reported id or fallback`() {
        val rackInput = AMSTray(amsIndex = -1, trayIndex = 2, spoolId = null, externalGlobalId = 249)
        assertEquals(249, rackInput.globalId(isExternal = true))

        val main = AMSTray(amsIndex = -1, trayIndex = 1, spoolId = null, externalGlobalId = 255)
        assertEquals(255, main.globalId(isExternal = true))

        assertEquals(254, AMSTray(amsIndex = -1, trayIndex = 0).globalId(isExternal = true))
        assertEquals(255, AMSTray(amsIndex = -1, trayIndex = 1).globalId(isExternal = true))
    }

    @Test
    fun `rack units are named for their model and do not take a regular number`() {
        val printer = Printer(
            id = "p",
            name = "P3C",
            model = "P3C",
            state = PrinterState.IDLE,
            nozzle = TemperatureReading(current = 25),
            bed = TemperatureReading(current = 25),
            lightOn = false,
            amsUnits = listOf(
                AMSUnit(index = 33, trays = emptyList(), amsType = 7),
                AMSUnit(index = 0, trays = emptyList(), amsType = 1),
            ),
        )
        assertEquals("AMS 3P", printer.amsUnitName(33))
        assertEquals("AMS 1", printer.amsUnitName(0))
        assertEquals(7, RackAMS.AMS_3P.slotCount)
        assertEquals(9, RackAMS.AMS_3H.slotCount)
    }

    @Test
    fun `reads short spool waiting reasons`() {
        assertTrue(QueuedPrint.isShortFilamentWait("Waiting for filament: PLA (20 g left, needs 300 g)"))
        assertTrue(QueuedPrint.isShortFilamentWait("Waiting for filament: PLA (needs 300 g)"))
        assertTrue(QueuedPrint.isShortFilamentWait("Waiting for filament: P1 (needs more filament)"))
        assertTrue(
            QueuedPrint.isShortFilamentWait(
                "Busy: Office | Waiting for filament: PETG (5 g left, needs 80 g) · priority in 2 h",
            ),
        )
    }

    @Test
    fun `ignores unloaded filament and unrelated waiting reasons`() {
        assertFalse(QueuedPrint.isShortFilamentWait("Waiting for filament: PLA #FFFFFF"))
        assertFalse(QueuedPrint.isShortFilamentWait("Waiting for filament: P1 (needs PLA #FFFFFF)"))
        assertFalse(QueuedPrint.isShortFilamentWait("Busy: Office P1S"))
        assertFalse(QueuedPrint.isShortFilamentWait("(needs 300 g)"))
        assertFalse(QueuedPrint.isShortFilamentWait(""))
        assertFalse(QueuedPrint.isShortFilamentWait(null))
    }

    @Test
    fun `only unstaged pending job gets Print Anyway`() {
        fun job(
            staged: Boolean,
            status: QueuedPrint.Status = QueuedPrint.Status.PENDING,
            reason: String?,
        ) = QueuedPrint(
            id = "q-1",
            bambuddyId = 1,
            name = "Clip",
            destination = "Any P1S",
            status = status,
            position = 1,
            isStaged = staged,
            waitingReason = reason,
        )

        val short = "Waiting for filament: PLA (needs 300 g)"
        assertTrue(job(staged = false, reason = short).waitsForShortFilament)
        assertFalse(job(staged = true, reason = short).waitsForShortFilament)
        assertFalse(job(staged = false, status = QueuedPrint.Status.PRINTING, reason = short).waitsForShortFilament)
        assertFalse(job(staged = false, reason = null).waitsForShortFilament)
    }
}
