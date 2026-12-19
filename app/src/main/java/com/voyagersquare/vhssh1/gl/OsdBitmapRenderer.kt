package com.voyagersquare.vhssh1.gl

import android.graphics.Bitmap
import android.graphics.Color
import com.voyagersquare.vhssh1.TapeFormat
import com.voyagersquare.vhssh1.TapeSpeed
import com.voyagersquare.vhssh1.TvStandard
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.ln

/**
 * Generates an authentic 1990s camcorder bitmap-matrix OSD (Panasonic / JVC / Sony style)
 * rendered onto an RGBA Bitmap at low virtual resolution so the pixels are then fed THROUGH
 * the YIQ composite chroma-bleed & halo GLSL shader — not pasted sharply on top.
 */
class OsdBitmapRenderer(
    private val width: Int = 384,
    private val height: Int = 288
) {
    val bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(width * height)

    fun render(
        isRecording: Boolean,
        elapsedMs: Long,
        tapeSpeed: TapeSpeed,
        tapeFormat: TapeFormat,
        tvStandard: TvStandard,
        batteryPercent: Int,
        showStatusMode: Boolean,
        showTapeSpeedOsd: Boolean,
        showBatteryOsd: Boolean,
        showCounterOsd: Boolean,
        showDate: Boolean,
        yearOverride: Int?,
        blinkPhase: Boolean,
        trackingOffset: Float,
        showZoomBar: Boolean = false,
        zoomRatio: Float = 1.0f,
        minZoom: Float = 0.6f,
        maxZoom: Float = 10.0f,
        osdModeHint: String? = null
    ) {
        pixels.fill(Color.TRANSPARENT)

        // Top-left: REC ● / STBY
        if (showStatusMode) {
            if (isRecording) {
                if (blinkPhase) {
                    drawFilledCircle(26, 23, 5, RED_OSD, outline = BLACK_OUTLINE)
                }
                drawText("REC", 37, 17, WHITE_OSD, scale = 2)
            } else {
                drawText("STBY", 22, 17, WHITE_OSD, scale = 2)
            }
        }

        // Top-left: tape speed, standard & format badge (moves up neatly if STBY/REC is hidden)
        if (showTapeSpeedOsd) {
            val speedY = if (showStatusMode) 36 else 17
            drawText(tapeSpeed.label, 22, speedY, WHITE_OSD, scale = 2)
            if (tapeSpeed == TapeSpeed.EP) {
                drawText("SLP", 52, speedY, WHITE_OSD, scale = 2)
                if (tapeFormat.osdBadge.isNotEmpty()) {
                    drawText(tapeFormat.osdBadge, 94, speedY + 3, AMBER_SOFT, scale = 1)
                }
            } else if (tvStandard == TvStandard.PAL_50I) {
                drawText("PAL", 56, speedY, AMBER_SOFT, scale = 1)
                if (tapeFormat.osdBadge.isNotEmpty()) {
                    drawText(tapeFormat.osdBadge, 56, speedY + 9, WHITE_OSD, scale = 1)
                }
            } else {
                drawText("NTSC", 56, speedY, AMBER_SOFT, scale = 1)
                if (tapeFormat.osdBadge.isNotEmpty()) {
                    drawText(tapeFormat.osdBadge, 56, speedY + 9, WHITE_OSD, scale = 1)
                }
            }
        }

        // Top-right: Battery icon
        if (showBatteryOsd) {
            drawBatteryIcon(width - 54, 17, batteryPercent)
        }

        // Top-right: Tape counter (moves up neatly if battery icon is hidden)
        if (showCounterOsd) {
            val counterY = if (showBatteryOsd) 36 else 17
            val totalSec = (elapsedMs / 1000L).coerceAtLeast(0L)
            val hrs = totalSec / 3600L
            val mins = (totalSec % 3600L) / 60L
            val secs = totalSec % 60L
            val counter = String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
            drawText(counter, width - 22 - textWidth(counter, 2), counterY, WHITE_OSD, scale = 2)
        }

        // Authentic camcorder W [||||  ] T motorized zoom gauge (appears while zooming)
        if (showZoomBar) {
            val barW = 104
            val barH = 8
            val bx = (width - barW) / 2
            val by = 22
            val safeMin = minZoom.coerceAtLeast(0.1f)
            val safeMax = maxZoom.coerceAtLeast(safeMin + 0.1f)
            val norm = (ln((zoomRatio.coerceIn(safeMin, safeMax) / safeMin).toDouble()) /
                ln((safeMax / safeMin).toDouble())).toFloat().coerceIn(0f, 1f)

            drawText("W", bx - 12, by, WHITE_OSD, scale = 1)
            drawText("T", bx + barW + 6, by, WHITE_OSD, scale = 1)
            fillRect(bx - 1, by - 1, barW + 2, barH + 2, BLACK_OUTLINE)
            fillRect(bx, by, barW, barH, Color.argb(150, 20, 20, 24))
            val fillW = (barW * norm).toInt().coerceIn(3, barW)
            fillRect(bx, by + 1, fillW, barH - 2, WHITE_OSD)

            val zoomText = String.format(Locale.US, "%.1fX", zoomRatio)
            drawText(zoomText, (width - textWidth(zoomText, 1)) / 2, by + 12, AMBER_SOFT, scale = 1)
        }

        // Brief tracking adjustment bar like an old VCR/camcorder
        if (kotlin.math.abs(trackingOffset) > 0.04f) {
            drawText("TRK", 22, height - 66, GREEN_OSD, scale = 1)
            val barX = 48
            val barY = height - 66
            val barW = 80
            fillRect(barX - 1, barY - 1, barW + 2, 9, BLACK_OUTLINE)
            fillRect(barX, barY, barW, 7, Color.argb(140, 20, 40, 20))
            val knobX = barX + (((trackingOffset + 1f) * 0.5f) * (barW - 6)).toInt()
            fillRect(knobX.coerceIn(barX, barX + barW - 6), barY, 6, 7, GREEN_OSD)
        }

        if (osdModeHint != null) {
            val w = textWidth(osdModeHint, 2)
            drawText(osdModeHint, (width - w) / 2, height / 2 - 8, WHITE_OSD, scale = 2)
        }

        if (showDate) {
            val now = LocalDateTime.now()
            val displayYear = yearOverride ?: now.year
            val dateLine: String
            val timeLine: String
            if (tvStandard == TvStandard.PAL_50I) {
                // Classic European / Croatian camcorder stamp
                dateLine = String.format(
                    Locale.US,
                    "%02d.%02d.%04d",
                    now.dayOfMonth,
                    now.monthValue,
                    displayYear
                )
                timeLine = String.format(
                    Locale.US,
                    "%02d:%02d",
                    now.hour,
                    now.minute
                )
            } else {
                // Classic 90s NTSC camcorder stamp
                val months = arrayOf(
                    "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
                    "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"
                )
                val mon = months[(now.monthValue - 1).coerceIn(0, 11)]
                val hour12 = when {
                    now.hour == 0 -> 12
                    now.hour > 12 -> now.hour - 12
                    else -> now.hour
                }
                val amPm = if (now.hour >= 12) "PM" else "AM"
                dateLine = String.format(Locale.US, "%s.%02d %04d", mon, now.dayOfMonth, displayYear)
                timeLine = String.format(Locale.US, "%2d:%02d %s", hour12, now.minute, amPm)
            }

            // Bottom-left double-line classic camcorder stamp
            val yBase = height - 44
            drawText(timeLine, 22, yBase, WHITE_OSD, scale = 2)
            drawText(dateLine, 22, yBase + 18, WHITE_OSD, scale = 2)
        }

        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    }

    private fun drawBatteryIcon(x: Int, y: Int, percent: Int) {
        val w = 28
        val h = 12
        // Outline + cap
        fillRect(x - 1, y - 1, w + 2, h + 2, BLACK_OUTLINE)
        fillRect(x + w + 1, y + 3, 3, h - 6, BLACK_OUTLINE)
        fillRect(x + w, y + 4, 3, h - 8, WHITE_OSD)
        // Hollow interior border
        drawRectBorder(x, y, w, h, WHITE_OSD)
        val innerW = w - 4
        val segments = 3
        val filled = when {
            percent > 66 -> 3
            percent > 33 -> 2
            percent > 12 -> 1
            else -> 0
        }
        val segW = (innerW - (segments - 1)) / segments
        val segColor = if (filled <= 1) RED_OSD else WHITE_OSD
        for (i in 0 until filled) {
            fillRect(x + 2 + i * (segW + 1), y + 2, segW, h - 4, segColor)
        }
    }

    private fun drawRectBorder(x: Int, y: Int, w: Int, h: Int, color: Int) {
        fillRect(x, y, w, 1, color)
        fillRect(x, y + h - 1, w, 1, color)
        fillRect(x, y, 1, h, color)
        fillRect(x + w - 1, y, 1, h, color)
    }

    private fun fillRect(x: Int, y: Int, w: Int, h: Int, color: Int) {
        val x0 = x.coerceIn(0, width)
        val y0 = y.coerceIn(0, height)
        val x1 = (x + w).coerceIn(0, width)
        val y1 = (y + h).coerceIn(0, height)
        for (py in y0 until y1) {
            val row = py * width
            for (px in x0 until x1) {
                pixels[row + px] = color
            }
        }
    }

    private fun drawFilledCircle(cx: Int, cy: Int, r: Int, color: Int, outline: Int) {
        val rOut = r + 1
        for (dy in -rOut..rOut) {
            for (dx in -rOut..rOut) {
                val distSq = dx * dx + dy * dy
                if (distSq <= rOut * rOut) {
                    setPixel(cx + dx, cy + dy, outline)
                }
            }
        }
        for (dy in -r..r) {
            for (dx in -r..r) {
                if (dx * dx + dy * dy <= r * r) {
                    setPixel(cx + dx, cy + dy, color)
                }
            }
        }
    }

    private fun textWidth(text: String, scale: Int): Int {
        if (text.isEmpty()) return 0
        return text.length * (6 * scale) - scale
    }

    private fun drawText(text: String, startX: Int, startY: Int, color: Int, scale: Int) {
        var cursorX = startX
        for (ch in text.uppercase(Locale.US)) {
            val glyph = FONT_5X7[ch] ?: FONT_5X7[' ']!!
            // 1px dark shadow/outline pass first so white text reads clearly over bright sky
            for (row in 0 until 7) {
                val bits = glyph[row]
                for (col in 0 until 5) {
                    if ((bits shr (4 - col)) and 1 == 1) {
                        val px = cursorX + col * scale
                        val py = startY + row * scale
                        fillRect(px - 1, py - 1, scale + 2, scale + 2, BLACK_OUTLINE)
                    }
                }
            }
            // Foreground pass
            for (row in 0 until 7) {
                val bits = glyph[row]
                for (col in 0 until 5) {
                    if ((bits shr (4 - col)) and 1 == 1) {
                        val px = cursorX + col * scale
                        val py = startY + row * scale
                        fillRect(px, py, scale, scale, color)
                    }
                }
            }
            cursorX += 6 * scale
        }
    }

    private fun setPixel(x: Int, y: Int, color: Int) {
        if (x in 0 until width && y in 0 until height) {
            pixels[y * width + x] = color
        }
    }

    companion object {
        private val WHITE_OSD = Color.argb(245, 240, 238, 224)
        private val AMBER_SOFT = Color.argb(235, 242, 204, 128)
        private val RED_OSD = Color.argb(248, 235, 42, 34)
        private val GREEN_OSD = Color.argb(240, 120, 245, 118)
        private val BLACK_OUTLINE = Color.argb(200, 10, 10, 12)

        // Authentic 5x7 camcorder character generator bitmap font
        private val FONT_5X7: Map<Char, IntArray> = mapOf(
            ' ' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000),
            '.' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b01100, 0b01100),
            ':' to intArrayOf(0b00000, 0b01100, 0b01100, 0b00000, 0b01100, 0b01100, 0b00000),
            '-' to intArrayOf(0b00000, 0b00000, 0b00000, 0b11111, 0b00000, 0b00000, 0b00000),
            '+' to intArrayOf(0b00000, 0b00100, 0b00100, 0b11111, 0b00100, 0b00100, 0b00000),
            '/' to intArrayOf(0b00001, 0b00010, 0b00100, 0b00100, 0b01000, 0b10000, 0b00000),
            '0' to intArrayOf(0b01110, 0b10001, 0b10011, 0b10101, 0b11001, 0b10001, 0b01110),
            '1' to intArrayOf(0b00100, 0b01100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110),
            '2' to intArrayOf(0b01110, 0b10001, 0b00001, 0b00110, 0b01000, 0b10000, 0b11111),
            '3' to intArrayOf(0b11110, 0b00001, 0b00001, 0b01110, 0b00001, 0b00001, 0b11110),
            '4' to intArrayOf(0b00010, 0b00110, 0b01010, 0b10010, 0b11111, 0b00010, 0b00010),
            '5' to intArrayOf(0b11111, 0b10000, 0b11110, 0b00001, 0b00001, 0b10001, 0b01110),
            '6' to intArrayOf(0b00110, 0b01000, 0b10000, 0b11110, 0b10001, 0b10001, 0b01110),
            '7' to intArrayOf(0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b01000, 0b01000),
            '8' to intArrayOf(0b01110, 0b10001, 0b10001, 0b01110, 0b10001, 0b10001, 0b01110),
            '9' to intArrayOf(0b01110, 0b10001, 0b10001, 0b01111, 0b00001, 0b00010, 0b01100),
            'A' to intArrayOf(0b01110, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001),
            'B' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10001, 0b10001, 0b11110),
            'C' to intArrayOf(0b01110, 0b10001, 0b10000, 0b10000, 0b10000, 0b10001, 0b01110),
            'D' to intArrayOf(0b11100, 0b10010, 0b10001, 0b10001, 0b10001, 0b10010, 0b11100),
            'E' to intArrayOf(0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b11111),
            'F' to intArrayOf(0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b10000),
            'G' to intArrayOf(0b01110, 0b10001, 0b10000, 0b10111, 0b10001, 0b10001, 0b01110),
            'H' to intArrayOf(0b10001, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001),
            'I' to intArrayOf(0b01110, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110),
            'J' to intArrayOf(0b00111, 0b00010, 0b00010, 0b00010, 0b10010, 0b10010, 0b01100),
            'K' to intArrayOf(0b10001, 0b10010, 0b10100, 0b11000, 0b10100, 0b10010, 0b10001),
            'L' to intArrayOf(0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b11111),
            'M' to intArrayOf(0b10001, 0b11011, 0b10101, 0b10101, 0b10001, 0b10001, 0b10001),
            'N' to intArrayOf(0b10001, 0b11001, 0b10101, 0b10011, 0b10001, 0b10001, 0b10001),
            'O' to intArrayOf(0b01110, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110),
            'P' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10000, 0b10000, 0b10000),
            'Q' to intArrayOf(0b01110, 0b10001, 0b10001, 0b10001, 0b10101, 0b10010, 0b01101),
            'R' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10100, 0b10010, 0b10001),
            'S' to intArrayOf(0b01111, 0b10000, 0b10000, 0b01110, 0b00001, 0b00001, 0b11110),
            'T' to intArrayOf(0b11111, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100),
            'U' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110),
            'V' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01010, 0b00100),
            'W' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10101, 0b10101, 0b11011, 0b10001),
            'X' to intArrayOf(0b10001, 0b10001, 0b01010, 0b00100, 0b01010, 0b10001, 0b10001),
            'Y' to intArrayOf(0b10001, 0b10001, 0b01010, 0b00100, 0b00100, 0b00100, 0b00100),
            'Z' to intArrayOf(0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b10000, 0b11111)
        )
    }
}
