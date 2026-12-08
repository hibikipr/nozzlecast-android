package com.victormanuel.nozzlecast.core.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

data class ArtRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float
        get() = left + width

    val bottom: Float
        get() = top + height

    val midY: Float
        get() = top + height / 2f

    /** Same semantics as CoreGraphics `CGRect.insetBy(dx:dy:)`: negative values expand outward. */
    fun inset(dx: Float, dy: Float): ArtRect = ArtRect(
        left = left + dx,
        top = top + dy,
        width = width - 2f * dx,
        height = height - 2f * dy,
    )

    fun offset(dx: Float, dy: Float): ArtRect = ArtRect(
        left = left + dx,
        top = top + dy,
        width = width,
        height = height,
    )
}

data class ArtSize(
    val width: Float,
    val height: Float,
)

enum class PrinterArtBackdropKind {
    DARK,
    LIGHT,
}

object PrinterArtCatalog {
    /** Behind light-bodied printers. Matches iOS `CoverImageProcessing.backdropDark`. */
    const val BACKDROP_DARK_ARGB: Long = 0xFF1F2329L

    /** Behind dark-bodied printers. Matches iOS `CoverImageProcessing.backdropLight`. */
    const val BACKDROP_LIGHT_ARGB: Long = 0xFFC4C9D1L

    const val PART_COLOR_ARGB: Long = 0xFFE8833AL
    const val IDLE_LIGHT_ARGB: Long = 0xFF6B6B70L
    const val OFFLINE_LIGHT_ARGB: Long = 0xFF3C404AL

    val ALL_ASSET_NAMES: List<String> = listOf(
        "PrinterA1",
        "PrinterA2L",
        "PrinterH2C",
        "PrinterH2D",
        "PrinterH2S",
        "PrinterH3C",
        "PrinterP1P",
        "PrinterP1S",
        "PrinterP2S",
        "PrinterP3C",
        "PrinterX1C",
        "PrinterX1E",
        "PrinterX2D",
        // Non-Bambu stand-ins (iOS repo: design/printer-art), drawn on the P-series layout.
        "PrinterGeneric",
        "PrinterCoreXY",
        "PrinterCartesian",
    )

    fun backdropFor(assetName: String?): PrinterArtBackdropKind? = when (assetName) {
        "PrinterH2C", "PrinterH3C", "PrinterP3C", "PrinterX1E", "PrinterCoreXY" -> PrinterArtBackdropKind.LIGHT
        "PrinterA1", "PrinterA2L", "PrinterH2D", "PrinterH2S",
        "PrinterP1P", "PrinterP1S", "PrinterP2S", "PrinterX1C", "PrinterX2D",
        "PrinterGeneric", "PrinterCartesian",
        -> PrinterArtBackdropKind.DARK
        else -> null
    }
}

/** States with continuous motion; the rest are drawn once without frame ticks. */
val PrinterState.isArtAnimated: Boolean
    get() = when (this) {
        PrinterState.PRINTING, PrinterState.PAUSED, PrinterState.FAILED -> true
        PrinterState.IDLE, PrinterState.OFFLINE, PrinterState.FINISHED -> false
    }

enum class PrinterArtLightRole {
    ACCENT,
    WARNING,
    IDLE,
    ACCENT_LIGHT,
    ERROR,
    OFFLINE,
}

/**
 * Per-model coordinates in the 640x640 artwork pixel space, ported from iOS `PrinterArtGeometry`.
 */
data class PrinterArtGeometry(
    val kind: Kind,
    val heads: List<ArtRect>,
    val travelStart: Float,
    val travelEnd: Float,
    val rail: ArtRect,
    val windowColorArgb: Long?,
    val railColorArgb: Long,
    val strip: ArtRect,
    val stripBaseArgb: Long,
    val screen: ArtRect?,
    val screenBaseArgb: Long,
    val partCenterX: Float,
    val floorY: Float,
    val partSize: ArtSize,
    val addedHead: ArtRect? = null,
    val addedRail: ArtRect? = null,
    val headColorArgb: Long = 0x00000000L,
) {
    enum class Kind {
        ENCLOSED,
        OPEN_FRAME,
    }

    fun headOffset(headPosition: Float): Float =
        travelStart + (travelEnd - travelStart) * headPosition

    companion object {
        const val CANVAS: Float = 640f

        fun forAsset(name: String?): PrinterArtGeometry? = when (name) {
            "PrinterH2C" -> wide(
                heads = listOf(ArtRect(289f, 258f, 36f, 46f)),
                strip = ArtRect(588f, 212f, 12f, 140f),
                greyBody = true,
            )

            "PrinterH2S" -> wide(
                heads = listOf(ArtRect(289f, 258f, 36f, 46f)),
                strip = ArtRect(589f, 213f, 10f, 138f),
                greyBody = false,
            )

            "PrinterH2D" -> wide(
                heads = listOf(ArtRect(207f, 258f, 33f, 46f), ArtRect(382f, 258f, 32f, 46f)),
                strip = ArtRect(589f, 213f, 10f, 138f),
                greyBody = false,
            )

            "PrinterP1S", "PrinterP2S", "PrinterX1C", "PrinterX2D" -> narrow(
                strip = ArtRect(539f, 213f, 10f, 138f),
                greyBody = false,
            )

            "PrinterX1E" -> narrow(
                strip = ArtRect(538f, 212f, 12f, 140f),
                greyBody = true,
            )

            "PrinterP1P" -> narrow(
                strip = ArtRect(539f, 213f, 10f, 138f),
                greyBody = false,
            ).copy(
                heads = listOf(ArtRect(295f, 257f, 36f, 48f)),
                windowColorArgb = 0xFF8B8F96L,
                railColorArgb = 0xFF979EA8L,
            )

            "PrinterH3C" -> {
                val rail = ArtRect(200f, 340f, 147f, 5f)
                val head = ArtRect(261f, 327f, 26f, 30f)
                val margin = 4f
                PrinterArtGeometry(
                    kind = Kind.ENCLOSED,
                    heads = emptyList(),
                    travelStart = rail.left + margin - head.left,
                    travelEnd = rail.right - margin - head.right,
                    rail = rail,
                    windowColorArgb = 0xFF292935L,
                    railColorArgb = 0xFF5C6272L,
                    strip = ArtRect(367f, 305f, 9f, 87f),
                    stripBaseArgb = 0xFF4E6789L,
                    screen = ArtRect(194f, 247f, 46f, 8f),
                    screenBaseArgb = 0xFF323849L,
                    partCenterX = 273f,
                    floorY = 500f,
                    partSize = ArtSize(60f, 80f),
                    addedHead = head,
                    addedRail = rail,
                    headColorArgb = 0xFFB9BFC9L,
                )
            }

            "PrinterP3C" -> {
                val rail = ArtRect(193f, 368f, 140f, 5f)
                val head = ArtRect(250f, 355f, 26f, 30f)
                val margin = 4f
                PrinterArtGeometry(
                    kind = Kind.ENCLOSED,
                    heads = emptyList(),
                    travelStart = rail.left + margin - head.left,
                    travelEnd = rail.right - margin - head.right,
                    rail = rail,
                    windowColorArgb = 0xFF272532L,
                    railColorArgb = 0xFF5C6272L,
                    strip = ArtRect(353f, 331f, 8f, 87f),
                    stripBaseArgb = 0xFF3565B2L,
                    screen = ArtRect(184f, 278f, 44f, 8f),
                    screenBaseArgb = 0xFF323849L,
                    partCenterX = 263f,
                    floorY = 532f,
                    partSize = ArtSize(62f, 82f),
                    addedHead = head,
                    addedRail = rail,
                    headColorArgb = 0xFFB9BFC9L,
                )
            }

            "PrinterGeneric" -> narrowColored(window = 0xFF4A4640L, rail = 0xFF968D7EL, stripBase = 0xFFE3D9C6L, screenBase = 0xFF3A3F49L)
            "PrinterCoreXY" -> narrowColored(window = 0xFF3B424EL, rail = 0xFF7A8392L, stripBase = 0xFF343841L, screenBase = 0xFF14181FL)
            "PrinterCartesian" -> narrowColored(window = 0xFFE9EBEFL, rail = 0xFF979EA8L, stripBase = 0xFFC4C9D1L, screenBase = 0xFF3A3F49L)

            "PrinterA1" -> openFrame(strip = ArtRect(551f, 381f, 70f, 32f))
            "PrinterA2L" -> openFrame(strip = ArtRect(591f, 381f, 49f, 32f))
            else -> null
        }

        private fun wide(heads: List<ArtRect>, strip: ArtRect, greyBody: Boolean): PrinterArtGeometry =
            enclosed(
                heads = heads,
                railMinX = 88f,
                railMaxX = 551f,
                windowMinX = 69f,
                windowMaxX = 570f,
                screenX = 61f,
                strip = strip,
                greyBody = greyBody,
            )

        /** The non-Bambu art shares the P-series layout; only the flat colours under moving parts differ. */
        private fun narrowColored(window: Long, rail: Long, stripBase: Long, screenBase: Long): PrinterArtGeometry =
            narrow(strip = ArtRect(541f, 213f, 8f, 138f), greyBody = false).copy(
                windowColorArgb = window,
                railColorArgb = rail,
                stripBaseArgb = stripBase,
                screenBaseArgb = screenBase,
            )

        private fun narrow(strip: ArtRect, greyBody: Boolean): PrinterArtGeometry =
            enclosed(
                heads = listOf(ArtRect(295f, 258f, 36f, 46f)),
                railMinX = 138f,
                railMaxX = 501f,
                windowMinX = 119f,
                windowMaxX = 520f,
                screenX = 111f,
                strip = strip,
                greyBody = greyBody,
            )

        private fun enclosed(
            heads: List<ArtRect>,
            railMinX: Float,
            railMaxX: Float,
            windowMinX: Float,
            windowMaxX: Float,
            screenX: Float,
            strip: ArtRect,
            greyBody: Boolean,
        ): PrinterArtGeometry {
            val left = heads.minOf { it.left }
            val right = heads.maxOf { it.right }
            val margin = 8f
            return PrinterArtGeometry(
                kind = Kind.ENCLOSED,
                heads = heads,
                travelStart = railMinX + margin - left,
                travelEnd = railMaxX - margin - right,
                rail = ArtRect(railMinX, 275f, railMaxX - railMinX, 12f),
                windowColorArgb = if (greyBody) 0xFF414751L else 0xFF484D56L,
                railColorArgb = if (greyBody) 0xFF888F9AL else 0xFF89909BL,
                strip = strip,
                stripBaseArgb = if (greyBody) 0xFF9AA1ADL else 0xFFEDEFF3L,
                screen = ArtRect(screenX, 127f, 82f, 11f),
                screenBaseArgb = 0xFF3A3F49L,
                partCenterX = (windowMinX + windowMaxX) / 2f,
                floorY = 478f,
                partSize = ArtSize(88f, 96f),
            )
        }

        private fun openFrame(strip: ArtRect): PrinterArtGeometry {
            val carriage = ArtRect(270f, 200f, 100f, 110f)
            return PrinterArtGeometry(
                kind = Kind.OPEN_FRAME,
                heads = listOf(carriage),
                travelStart = 150f - carriage.midY,
                travelEnd = 290f - carriage.midY,
                rail = ArtRect(310f, 96f, 20f, 251f),
                windowColorArgb = null,
                railColorArgb = 0xFF9AA1ADL,
                strip = strip,
                stripBaseArgb = 0xFF2C5AB9L,
                screen = null,
                screenBaseArgb = 0x00000000L,
                partCenterX = 320f,
                floorY = 486f,
                partSize = ArtSize(70f, 80f),
            )
        }
    }
}

/** One animation frame: where moving parts sit and how status lights/screens are tinted. */
data class PrinterPose(
    val headPosition: Float,
    val partHeight: Float,
    val partScale: Float = 1f,
    val screenFill: Float,
    val lightRole: PrinterArtLightRole,
    val lightOpacity: Float,
    val screenOpacity: Float,
    val shakeX: Float = 0f,
) {
    companion object {
        private fun mod(t: Double, period: Double): Double = ((t % period) + period) % period
        private fun wave(time: Double, period: Double): Double = (1.0 - cos(time / period * 2.0 * PI)) / 2.0
        private fun ramp(time: Double, period: Double, until: Double = 0.88): Double =
            min(mod(time, period) / period / until, 1.0)

        private fun blink(time: Double, period: Double): Double =
            if (mod(time, period) < period / 2.0) 1.0 else 0.15

        fun compute(state: PrinterState, timeSeconds: Double, animated: Boolean): PrinterPose = when (state) {
            PrinterState.PRINTING -> {
                val growth = if (animated) 0.08 + 0.92 * ramp(timeSeconds, 9.0) else 0.6
                PrinterPose(
                    headPosition = (if (animated) wave(timeSeconds, 5.2) else 0.5).toFloat(),
                    partHeight = growth.toFloat(),
                    screenFill = growth.toFloat(),
                    lightRole = PrinterArtLightRole.ACCENT,
                    lightOpacity = (if (animated) 0.4 + 0.6 * (1.0 - wave(timeSeconds, 1.8)) else 1.0).toFloat(),
                    screenOpacity = 1f,
                )
            }

            PrinterState.PAUSED -> PrinterPose(
                headPosition = 0f,
                partHeight = 0.45f,
                screenFill = 0.45f,
                lightRole = PrinterArtLightRole.WARNING,
                lightOpacity = (if (animated) 0.25 + 0.75 * (1.0 - wave(timeSeconds, 2.4)) else 1.0).toFloat(),
                screenOpacity = (if (animated) blink(timeSeconds, 1.2) else 1.0).toFloat(),
            )

            PrinterState.IDLE -> PrinterPose(
                headPosition = 0.5f,
                partHeight = 0f,
                screenFill = 1f,
                lightRole = PrinterArtLightRole.IDLE,
                lightOpacity = 1f,
                screenOpacity = 1f,
            )

            PrinterState.FINISHED -> {
                val scale = if (animated) {
                    val phase = mod(timeSeconds, 3.2) / 3.2
                    if (phase > 0.72 && phase < 0.92) {
                        1.0 + 0.08 * sin((phase - 0.72) / 0.2 * PI)
                    } else {
                        1.0
                    }
                } else {
                    1.0
                }
                PrinterPose(
                    headPosition = 1f,
                    partHeight = 1f,
                    partScale = scale.toFloat(),
                    screenFill = 1f,
                    lightRole = PrinterArtLightRole.ACCENT_LIGHT,
                    lightOpacity = 1f,
                    screenOpacity = 1f,
                )
            }

            PrinterState.FAILED -> {
                val opacity = (if (animated) blink(timeSeconds, 0.8) else 1.0).toFloat()
                val shake = if (animated) {
                    val phase = mod(timeSeconds, 3.0)
                    if (phase < 0.24) {
                        4.0 * sin(phase / 0.24 * 3.0 * PI) * (1.0 - phase / 0.24)
                    } else {
                        0.0
                    }
                } else {
                    0.0
                }
                PrinterPose(
                    headPosition = 0.62f,
                    partHeight = 0.37f,
                    screenFill = 1f,
                    lightRole = PrinterArtLightRole.ERROR,
                    lightOpacity = opacity,
                    screenOpacity = opacity,
                    shakeX = shake.toFloat(),
                )
            }

            PrinterState.OFFLINE -> PrinterPose(
                headPosition = 0.5f,
                partHeight = 0f,
                screenFill = 0f,
                lightRole = PrinterArtLightRole.OFFLINE,
                lightOpacity = 1f,
                screenOpacity = 1f,
            )
        }
    }
}
