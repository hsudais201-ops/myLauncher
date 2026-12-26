package dev.mclauncher.app

import kotlin.math.cos
import kotlin.math.sin

/** One texel of the skin on screen. [points] is x,y for four corners, in model units, y down. */
class SkinQuad(val points: FloatArray, val color: Int, val depth: Float)

private class Vec(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec) = Vec(x + o.x, y + o.y, z + o.z)
    operator fun times(s: Float) = Vec(x * s, y * s, z * s)
}

/** A box of the player model: size in texels, lowest corner, and where its texture starts. */
private class Part(
    val w: Int, val h: Int, val d: Int, val x: Float, val y: Float, val z: Float,
    val u: Int, val v: Int, val grow: Float = 0f, val mirrored: Boolean = false,
)

/**
 * The player model drawn from a skin, as the player sees it. [pixel] reads the skin (ARGB) and
 * [width] and [height] are its size: 64x64 (or a multiple), or the old 64x32 layout.
 */
object SkinModel {
    fun quads(width: Int, height: Int, pixel: (Int, Int) -> Int, yaw: Float, pitch: Float): List<SkinQuad> {
        val scale = width / 64
        if (scale < 1 || height < 32 * scale) return emptyList()
        fun texel(u: Int, v: Int) = pixel(u * scale, v * scale)
        val old = height < 64 * scale
        // Narrow-arm skins leave this column of the right arm empty.
        val arm = if (!old && texel(54, 20) ushr 24 == 0) 3 else 4
        val parts = mutableListOf(
            Part(8, 8, 8, -4f, 24f, -4f, 0, 0),
            Part(8, 12, 4, -4f, 12f, -2f, 16, 16),
            Part(arm, 12, 4, -4f - arm, 12f, -2f, 40, 16),
            Part(4, 12, 4, -4f, 0f, -2f, 0, 16),
            if (old) Part(arm, 12, 4, 4f, 12f, -2f, 40, 16, mirrored = true)
            else Part(arm, 12, 4, 4f, 12f, -2f, 32, 48),
            if (old) Part(4, 12, 4, 0f, 0f, -2f, 0, 16, mirrored = true)
            else Part(4, 12, 4, 0f, 0f, -2f, 16, 48),
        )
        // Old skins often fill the unused hat area with a solid colour; then there is no hat.
        val hat = !old || (32 until 64).any { u -> (0 until 16).any { v -> texel(u, v) ushr 24 == 0 } }
        if (hat) parts += Part(8, 8, 8, -4f, 24f, -4f, 32, 0, grow = 0.5f)
        if (!old) {
            parts += Part(8, 12, 4, -4f, 12f, -2f, 16, 32, grow = 0.25f)
            parts += Part(arm, 12, 4, -4f - arm, 12f, -2f, 40, 32, grow = 0.25f)
            parts += Part(arm, 12, 4, 4f, 12f, -2f, 48, 48, grow = 0.25f)
            parts += Part(4, 12, 4, -4f, 0f, -2f, 0, 32, grow = 0.25f)
            parts += Part(4, 12, 4, 0f, 0f, -2f, 0, 48, grow = 0.25f)
        }

        fun turn(p: Vec): Vec {
            val x = p.x * cos(yaw) + p.z * sin(yaw)
            val z = -p.x * sin(yaw) + p.z * cos(yaw)
            return Vec(x, p.y * cos(pitch) - z * sin(pitch), p.y * sin(pitch) + z * cos(pitch))
        }

        val result = mutableListOf<SkinQuad>()
        for (part in parts) {
            val w = part.w
            val h = part.h
            val d = part.d
            val x0 = part.x - part.grow
            val x1 = part.x + w + part.grow
            val y0 = part.y - part.grow
            val y1 = part.y + h + part.grow
            val z0 = part.z - part.grow
            val z1 = part.z + d + part.grow

            // A face: texture rectangle, the corner its top-left goes to, its two edges and normal.
            fun face(u: Int, v: Int, columns: Int, rows: Int, corner: Vec, across: Vec, down: Vec, normal: Vec) {
                if (turn(normal).z <= 0.001f) return // facing away
                for (i in 0 until columns) for (j in 0 until rows) {
                    val color = texel(u + if (part.mirrored) columns - 1 - i else i, v + j)
                    if (color ushr 24 == 0) continue
                    val corners = listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1).map { (a, b) ->
                        turn(corner + across * ((i + a).toFloat() / columns) + down * ((j + b).toFloat() / rows) +
                            Vec(0f, -16f, 0f))
                    }
                    val points = FloatArray(8)
                    corners.forEachIndexed { n, c ->
                        points[n * 2] = c.x
                        points[n * 2 + 1] = -c.y
                    }
                    result += SkinQuad(points, color, corners.sumOf { it.z.toDouble() }.toFloat() / 4)
                }
            }

            val wide = Vec(x1 - x0, 0f, 0f)
            val deep = Vec(0f, 0f, z1 - z0)
            val tall = Vec(0f, y0 - y1, 0f)
            // A mirrored limb shows each side texture on the other side.
            val minusSide = if (part.mirrored) part.u + d + w else part.u
            val plusSide = if (part.mirrored) part.u else part.u + d + w
            face(part.u + d, part.v + d, w, h, Vec(x0, y1, z1), wide, tall, Vec(0f, 0f, 1f))
            face(part.u + 2 * d + w, part.v + d, w, h, Vec(x1, y1, z0), wide * -1f, tall, Vec(0f, 0f, -1f))
            face(minusSide, part.v + d, d, h, Vec(x0, y1, z0), deep, tall, Vec(-1f, 0f, 0f))
            face(plusSide, part.v + d, d, h, Vec(x1, y1, z1), deep * -1f, tall, Vec(1f, 0f, 0f))
            face(part.u + d, part.v, w, d, Vec(x0, y1, z0), wide, deep, Vec(0f, 1f, 0f))
            face(part.u + d + w, part.v, w, d, Vec(x0, y0, z1), wide, deep * -1f, Vec(0f, -1f, 0f))
        }
        return result.sortedBy { it.depth } // farthest first
    }
}
