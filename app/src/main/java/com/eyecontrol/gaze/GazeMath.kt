package com.eyecontrol.gaze

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt

data class Point(val x: Float, val y: Float) {
    fun distance(other: Point) = hypot(x - other.x, y - other.y)
    fun lerp(other: Point, amount: Float) = Point(
        x + (other.x - x) * amount,
        y + (other.y - y) * amount,
    )
}

data class Landmark(val x: Float, val y: Float, val z: Float)

data class GazeSample(
    val eyeX: Float,
    val eyeY: Float,
    val headX: Float,
    val headY: Float,
    val yaw: Float,
    val pitch: Float,
    val distance: Float,
    val at: Long,
) {
    val pose get() = listOf(headX, headY, yaw, pitch, distance)

    fun features(): List<Double> {
        val x = eyeX * 5.0
        val y = eyeY * 7.0
        return listOf(
            1.0, x, y, x * y, x * x, y * y,
            headX.toDouble(), headY.toDouble(), yaw.toDouble(), pitch.toDouble(),
            distance.toDouble(),
        )
    }
}

enum class Signal { WAITING, GOOD, NO_FACE, BLINK, LIGHT, DISTANCE, ANGLE }

data class Reading(
    val signal: Signal,
    val sample: GazeSample? = null,
    val light: Int = 0,
    val processingMs: Long = 0,
    val fps: Int = 0,
)

object IrisTracker {
    fun estimate(
        landmarks: List<Landmark>,
        aspect: Float,
        light: Int,
        at: Long,
    ): Reading {
        if (light < 29) return Reading(Signal.LIGHT, light = light)
        if (landmarks.size < 478) return Reading(Signal.NO_FACE, light = light)
        fun p(i: Int) = Point(landmarks[i].x * aspect, landmarks[i].y)
        val a = p(33)
        val b = p(263)
        val faceWidth = a.distance(b)
        if (faceWidth / aspect !in .13f.. .76f) return Reading(Signal.DISTANCE, light = light)
        val axis = Point((b.x - a.x) / faceWidth, (b.y - a.y) / faceWidth)
        fun project(from: Point, to: Point): Point {
            val dx = to.x - from.x
            val dy = to.y - from.y
            return Point(dx * axis.x + dy * axis.y, -dx * axis.y + dy * axis.x)
        }
        fun eye(left: Int, right: Int, upper: Int, lower: Int, center: Int): Point? {
            val first = p(left)
            val last = p(right)
            val width = project(first, last).x
            val opening = project(p(upper), p(lower)).y
            if (width <= .001f || opening / width < .115f) return null
            val middle = first.lerp(last, .5f)
            val ring = (center + 1..center + 4).map(::p)
            val iris = p(center).lerp(Point(ring.map { it.x }.average().toFloat(),
                ring.map { it.y }.average().toFloat()), .42f)
            val relative = project(middle, iris)
            return Point(relative.x / width, relative.y / width)
        }
        val left = eye(33, 133, 159, 145, 468)
        val right = eye(362, 263, 386, 374, 473)
        val nose = project(a.lerp(b, .5f), p(1))
        val yaw = (landmarks[263].z - landmarks[33].z) * aspect / faceWidth
        if (abs(yaw) > .58f || abs(axis.y) > .65f) return Reading(Signal.ANGLE, light = light)
        if (left == null || right == null) return Reading(Signal.BLINK, light = light)
        if (left.distance(right) > .30f) return Reading(Signal.ANGLE, light = light)
        val gaze = left.lerp(right, .5f)
        val center = a.lerp(b, .5f)
        return Reading(
            Signal.GOOD,
            GazeSample(
                eyeX = -gaze.x,
                eyeY = gaze.y,
                headX = (.5f - center.x / aspect) * 3f,
                headY = (center.y - .5f) * 3f,
                yaw = yaw,
                pitch = nose.y / faceWidth,
                distance = faceWidth / aspect,
                at = at,
            ),
            light,
        )
    }
}

class GazeProfile(
    val horizontal: List<Double>,
    val vertical: List<Double>,
    val neutralPose: List<Float>,
) {
    fun locate(sample: GazeSample): Point {
        val f = sample.features()
        return Point(
            horizontal.indices.sumOf { horizontal[it] * f[it] }.toFloat(),
            vertical.indices.sumOf { vertical[it] * f[it] }.toFloat(),
        )
    }

    fun moved(sample: GazeSample): Boolean {
        val limits = listOf(.40f, .43f, .27f, .17f, .10f)
        return sample.pose.zip(neutralPose).zip(limits).any { (pair, limit) ->
            abs(pair.first - pair.second) > limit
        }
    }

    companion object {
        const val FEATURE_COUNT = 11

        fun train(groups: List<Pair<Point, List<GazeSample>>>): GazeProfile? {
            if (groups.size < 9 || groups.any { it.second.isEmpty() }) return null
            val centers = groups.map { (_, samples) ->
                val x = samples.map { it.eyeX }.sorted()
                val y = samples.map { it.eyeY }.sorted()
                Point(x[x.size / 2], y[y.size / 2])
            }
            if (centers.maxOf { it.x } - centers.minOf { it.x } < .034f ||
                centers.maxOf { it.y } - centers.minOf { it.y } < .018f
            ) return null
            val matrix = Array(FEATURE_COUNT) { DoubleArray(FEATURE_COUNT + 2) }
            groups.forEachIndexed { index, (target, samples) ->
                val nearest = samples.sortedBy { Point(it.eyeX, it.eyeY).distance(centers[index]) }
                    .take((samples.size * 3 / 4).coerceAtLeast(1))
                val weight = 1.0 / nearest.size
                for (sample in nearest) {
                    val f = sample.features()
                    for (i in f.indices) {
                        for (j in f.indices) matrix[i][j] += weight * f[i] * f[j]
                        matrix[i][FEATURE_COUNT] += weight * f[i] * target.x
                        matrix[i][FEATURE_COUNT + 1] += weight * f[i] * target.y
                    }
                }
            }
            val penalty = listOf(.00001, .008, .008, .12, .15, .15, .18, .18, .16, .12, .13)
            for (p in matrix.indices) matrix[p][p] += penalty[p]
            for (p in matrix.indices) {
                val pivot = (p..matrix.lastIndex).maxBy { abs(matrix[it][p]) }
                val row = matrix[p]
                matrix[p] = matrix[pivot]
                matrix[pivot] = row
                val divisor = matrix[p][p]
                if (abs(divisor) < 1e-10) return null
                for (column in p until matrix[p].size) matrix[p][column] /= divisor
                for (i in matrix.indices) {
                    if (i == p) continue
                    val factor = matrix[i][p]
                    for (column in p until matrix[i].size) {
                        matrix[i][column] -= factor * matrix[p][column]
                    }
                }
            }
            val all = groups.flatMap { it.second }
            val profile = GazeProfile(
                matrix.map { it[FEATURE_COUNT] },
                matrix.map { it[FEATURE_COUNT + 1] },
                (0..4).map { feature ->
                    val values = all.map { it.pose[feature] }.sorted()
                    values[values.size / 2]
                },
            )
            val residuals = groups.map { (target, samples) ->
                samples.map { target.distance(profile.locate(it)) }.sorted()[samples.size / 2]
            }
            val rms = sqrt(residuals.map { it * it }.average())
            return profile.takeIf { rms < .20 && residuals.max() < .36f }
        }
    }
}

class GazeFilter {
    private var position: Point? = null
    private var previousAt = 0L

    fun reset() {
        position = null
        previousAt = 0
    }

    fun update(input: Point, at: Long, smoothing: Float): Point {
        val prior = position
        val dt = (at - previousAt).coerceIn(12, 150)
        val distance = prior?.distance(input) ?: 0f
        val tau = (22f + 260f * smoothing) / (1f + 25f * distance)
        val alpha = 1f - exp(-dt / tau)
        return when {
            prior == null || at - previousAt > 400 -> input
            distance < .006f + .012f * smoothing -> prior
            else -> prior.lerp(input, alpha)
        }.also {
            position = it
            previousAt = at
        }
    }
}

class DwellGate {
    data class Result(val progress: Float, val fire: Boolean)

    private var key: Any? = null
    private var anchor: Point? = null
    private var since = 0L
    private var last = 0L
    private var fired = false

    fun clear() {
        key = null
        anchor = null
        fired = false
        last = 0
    }

    fun interrupt() {
        if (!fired) clear()
    }

    fun update(target: Any, position: Point, time: Long, dwellMs: Int, radius: Float): Result {
        val oldAnchor = anchor
        if (key != target || oldAnchor == null || (time - last > 350 && !fired) ||
            oldAnchor.distance(position) > radius
        ) {
            key = target
            anchor = position
            since = time
            fired = false
        }
        last = time
        if (fired) return Result(0f, false)
        val progress = ((time - since).toFloat() / dwellMs).coerceIn(0f, 1f)
        if (progress < 1f) return Result(progress, false)
        fired = true
        return Result(1f, true)
    }
}
