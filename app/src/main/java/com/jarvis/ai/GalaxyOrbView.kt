package com.jarvis.ai

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Continuously animated, full-colour particle galaxy.
 *
 * The sphere itself contains particles only: no glyphs, orbit rings, labels,
 * grid lines or decorative symbols. Motion is a 3D spherical flow with a
 * gently intertwined, infinity-like drift.
 */
class GalaxyOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Mode { IDLE, LISTENING, THINKING, SPEAKING }

    private data class Particle(
        val latitude: Double,
        val longitude: Double,
        val phase: Double,
        val speed: Double,
        val hue: Float,
        val size: Float,
        val depthLayer: Float
    )

    private val particles = ArrayList<Particle>(760)
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val startedAt = System.nanoTime()
    private var mode = Mode.IDLE
    private var audioLevel = 0f

    init {
        isClickable = false
        contentDescription = "Animierte Galaxie aus farbigen Partikeln"
        val goldenAngle = PI * (3.0 - sqrt(5.0))
        val count = 760
        for (i in 0 until count) {
            val y = 1.0 - 2.0 * (i + 0.5) / count
            val latitude = kotlin.math.asin(y)
            val longitude = i * goldenAngle
            val depthLayer = when {
                i % 5 == 0 -> 0.34f + ((i * 37) % 62) / 100f
                i % 3 == 0 -> 0.68f + ((i * 19) % 31) / 100f
                else -> 0.90f + ((i * 13) % 11) / 100f
            }.coerceAtMost(1f)
            val hue = ((i * 137.50776) % 360.0).toFloat()
            val phase = (i * 2.399963).rem(2.0 * PI)
            val speed = 0.55 + ((i * 17) % 100) / 180.0
            val size = 0.55f + ((i * 29) % 100) / 100f * 1.05f
            particles.add(Particle(latitude, longitude, phase, speed, hue, size, depthLayer))
        }
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }

    fun setMode(next: Mode) {
        mode = next
        postInvalidateOnAnimation()
    }

    fun setAudioLevel(level: Float) {
        audioLevel = level.coerceIn(0f, 1f)
        if (mode == Mode.LISTENING) postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val widthPx = width.toFloat()
        val heightPx = height.toFloat()
        if (widthPx <= 0f || heightPx <= 0f) return

        val now = (System.nanoTime() - startedAt) / 1_000_000_000.0
        val cx = widthPx * 0.5f
        val cy = heightPx * 0.5f
        val radius = minOf(widthPx * 0.40f, heightPx * 0.46f)
        val listening = mode == Mode.LISTENING
        val thinking = mode == Mode.THINKING
        val speaking = mode == Mode.SPEAKING
        val energy = when {
            speaking -> 1.0f
            listening -> 0.50f + audioLevel * 0.9f
            thinking -> 0.88f
            else -> 0.28f
        }
        val rotationSpeed = when {
            speaking -> 0.72
            listening -> 0.42
            thinking -> 1.15
            else -> 0.24
        }
        val pulse = when {
            speaking -> 1.0 + 0.065 * sin(now * 5.2)
            listening -> 1.0 + (0.018 + audioLevel * 0.055) * sin(now * 4.0)
            thinking -> 1.0 + 0.04 * sin(now * 3.2)
            else -> 1.0 + 0.012 * sin(now * 1.4)
        }

        // Soft coloured atmosphere behind the particle cloud, with no drawn rings.
        val haloRadius = radius * (1.30f + energy * 0.12f)
        glowPaint.shader = RadialGradient(
            cx, cy, haloRadius,
            intArrayOf(
                Color.argb(48, 37, 150, 255),
                Color.argb(24, 155, 66, 255),
                Color.argb(0, 0, 0, 0)
            ),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, haloRadius, glowPaint)

        val rotY = now * rotationSpeed
        val rotX = 0.20 * sin(now * 0.31) + 0.06 * sin(now * 0.73)
        val cyRot = cos(rotY)
        val syRot = sin(rotY)
        val cxRot = cos(rotX)
        val sxRot = sin(rotX)

        // Back-to-front draw order makes the sphere read as one rounded volume.
        val projected = ArrayList<ProjectedParticle>(particles.size)
        for (p in particles) {
            val theta = p.longitude + now * rotationSpeed * (0.30 + p.speed * 0.42)
            val latFlow = sin(now * (0.62 + p.speed * 0.16) + p.phase) * 0.030
            val latitude = p.latitude + latFlow
            val intertwine = sin(theta * 2.0 + now * 0.68 + p.phase) *
                cos(latitude * 2.0 - now * 0.46)
            val breathing = 1.0 + sin(now * (0.85 + p.speed * 0.22) + p.phase) * 0.022 * energy
            val r = p.depthLayer * breathing * pulse + intertwine * 0.026 * energy

            val x = cos(latitude) * cos(theta) * r
            val y = sin(latitude) * r
            val z = cos(latitude) * sin(theta) * r

            val x1 = x * cyRot - z * syRot
            val z1 = x * syRot + z * cyRot
            val y1 = y * cxRot - z1 * sxRot
            val z2 = y * sxRot + z1 * cxRot
            val perspective = 1.0 / (1.0 - z2 * 0.19)
            val depth = ((z2 + 1.0) * 0.5).toFloat()

            projected.add(
                ProjectedParticle(
                    cx + (x1 * radius * perspective).toFloat(),
                    cy + (y1 * radius * perspective).toFloat(),
                    depth,
                    p,
                    perspective.toFloat()
                )
            )
        }
        projected.sortBy { it.depth }

        val hueDrift = (now * if (speaking) 15.0 else 5.5) % 360.0
        for (point in projected) {
            val front = point.depth
            val alpha = (42 + front * 206).toInt().coerceIn(30, 248)
            val hue = ((point.particle.hue + hueDrift) % 360.0).toFloat()
            val saturation = (0.64f + front * 0.29f).coerceIn(0f, 1f)
            val value = (0.65f + front * 0.35f).coerceIn(0f, 1f)
            particlePaint.color = Color.HSVToColor(alpha, floatArrayOf(hue, saturation, value))
            particlePaint.alpha = alpha

            val sizeBoost = when {
                speaking -> 1.18f
                listening -> 1.0f + audioLevel * 0.38f
                thinking -> 1.12f
                else -> 1f
            }
            val dotSize = (point.particle.size * dp(0.85f) * point.perspective * sizeBoost)
                .coerceIn(dp(0.55f), dp(3.0f))
            canvas.drawCircle(point.x, point.y, dotSize, particlePaint)

            if (point.particle.size > 1.40f && front > 0.64f) {
                particlePaint.color = Color.HSVToColor(
                    (alpha * 0.20f).toInt().coerceIn(10, 70),
                    floatArrayOf(hue, 0.45f, 1f)
                )
                canvas.drawCircle(point.x, point.y, dotSize * 2.8f, particlePaint)
            }
        }

        glowPaint.shader = null
        postInvalidateOnAnimation()
    }

    private data class ProjectedParticle(
        val x: Float,
        val y: Float,
        val depth: Float,
        val particle: Particle,
        val perspective: Float
    )

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
