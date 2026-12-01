package com.eyecontrol.gaze

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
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
    val fps: Int = 0,
    val headPose: HeadPose? = null,
    val eyes: EyeOpenness? = null,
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
        fun opening(left: Int, right: Int, upper: Int, lower: Int): Float {
            val width = project(p(left), p(right)).x
            return if (width > .001f) project(p(upper), p(lower)).y / width else Float.NaN
        }
        fun eye(left: Int, right: Int, center: Int): Point {
            val first = p(left)
            val last = p(right)
            val width = project(first, last).x
            val middle = first.lerp(last, .5f)
            val ring = (center + 1..center + 4).map(::p)
            val iris = p(center).lerp(Point(ring.map { it.x }.average().toFloat(),
                ring.map { it.y }.average().toFloat()), .42f)
            val relative = project(middle, iris)
            return Point(relative.x / width, relative.y / width)
        }
        val nose = project(a.lerp(b, .5f), p(1))
        val yaw = (landmarks[263].z - landmarks[33].z) * aspect / faceWidth
        val leftOpen = opening(33, 133, 159, 145)
        val rightOpen = opening(362, 263, 386, 374)
        if (!leftOpen.isFinite() || !rightOpen.isFinite() || abs(yaw) > .58f || abs(axis.y) > .65f) {
            return Reading(Signal.ANGLE, light = light)
        }
        val eyes = EyeOpenness(leftOpen, rightOpen, at)
        if (leftOpen < .115f || rightOpen < .115f) return Reading(Signal.BLINK, light = light, eyes = eyes)
        val left = eye(33, 133, 468)
        val right = eye(362, 263, 473)
        if (left.distance(right) > .30f) return Reading(Signal.ANGLE, light = light, eyes = eyes)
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
            eyes = eyes,
        )
    }
}

class GazeProfile(
    val horizontal: List<Double>,
    val vertical: List<Double>,
    val neutralPose: List<Float>,
) {
    fun locate(sample: GazeSample): Point {
        val features = sample.features().toMutableList()
        for (i in neutralPose.indices) {
            val center = neutralPose[i].toDouble()
            val radius = POSE_LIMITS[i]
            features[i + 6] = features[i + 6].coerceIn(center - radius, center + radius)
        }
        return Point(
            horizontal.indices.sumOf { horizontal[it] * features[it] }.toFloat(),
            vertical.indices.sumOf { vertical[it] * features[it] }.toFloat(),
        )
    }

    companion object {
        const val FEATURE_COUNT = 11
        private val POSE_LIMITS = doubleArrayOf(.40, .43, .27, .17, .10)

        fun train(groups: List<Pair<Point, List<GazeSample>>>): GazeProfile? {
            if (groups.size < 9 || groups.any { it.second.isEmpty() }) return null
            val centers = groups.map { (_, samples) -> irisMedian(samples) }
            if (centers.maxOf { it.x } - centers.minOf { it.x } < .034f ||
                centers.maxOf { it.y } - centers.minOf { it.y } < .018f
            ) return null
            return fit(groups, centers, FEATURE_COUNT) ?: fit(groups, centers, 3)
        }

        private fun fit(
            groups: List<Pair<Point, List<GazeSample>>>,
            centers: List<Point>,
            featureCount: Int,
        ): GazeProfile? {
            val matrix = Array(featureCount) { DoubleArray(featureCount + 2) }
            groups.forEachIndexed { index, (target, samples) ->
                val training = if (samples.size >= 8) samples.filterIndexed { i, _ -> i % 4 != 3 } else samples
                val nearest = training.sortedBy { Point(it.eyeX, it.eyeY).distance(centers[index]) }
                    .take((training.size * 4 / 5).coerceAtLeast(1))
                val weight = 1.0 / nearest.size
                for (sample in nearest) {
                    val f = sample.features()
                    for (i in 0 until featureCount) {
                        for (j in 0 until featureCount) matrix[i][j] += weight * f[i] * f[j]
                        matrix[i][featureCount] += weight * f[i] * target.x
                        matrix[i][featureCount + 1] += weight * f[i] * target.y
                    }
                }
            }
            val penalty = listOf(.00001, .008, .008, .35, .50, .50, .55, .55, .45, .40, .40)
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
                List(FEATURE_COUNT) { matrix.getOrNull(it)?.get(featureCount) ?: 0.0 },
                List(FEATURE_COUNT) { matrix.getOrNull(it)?.get(featureCount + 1) ?: 0.0 },
                (0..4).map { feature ->
                    val values = all.map { it.pose[feature] }.sorted()
                    values[values.size / 2]
                },
            )
            val errors = groups.map { (target, samples) ->
                val validation = if (samples.size >= 8) samples.filterIndexed { i, _ -> i % 4 == 3 } else samples
                validation.map { target.distance(profile.locate(it)) }.sorted()
            }
            val typical = errors.map { it[(it.size - 1) / 2] }
            val rms = sqrt(typical.map { it * it }.average())
            val linear = featureCount == 3
            val noiseLimit = if (linear) .25f else .20f
            val noisyTargets = errors.count { it[(it.size * 4 / 5).coerceAtMost(it.lastIndex)] > noiseLimit }
            val rmsLimit = if (linear) .16 else .12
            val worstLimit = if (linear) .27f else .23f
            return profile.takeIf { rms < rmsLimit && typical.max() < worstLimit && noisyTargets <= 2 }
        }
    }
}

internal fun irisMedian(samples: List<GazeSample>): Point = Point(
    median(samples.map { it.eyeX }), median(samples.map { it.eyeY }),
)

private fun median(values: List<Float>): Float = values.sorted()[values.size / 2]

private fun medianOfThree(a: Float, b: Float, c: Float): Float = max(min(a, b), min(max(a, b), c))

class GazeFilter {
    private var position: Point? = null
    private var previousAt = 0L
    private var older: Point? = null
    private var latest: Point? = null

    fun reset() {
        position = null
        previousAt = 0
        older = null
        latest = null
    }

    fun update(input: Point, at: Long, smoothing: Float): Point {
        val prior = position
        val elapsed = at - previousAt
        previousAt = at
        if (prior == null || elapsed > 400) {
            older = input
            latest = input
            position = input
            return input
        }
        val a = older ?: input
        val b = latest ?: input
        older = b
        latest = input
        val measured = Point(medianOfThree(a.x, b.x, input.x), medianOfThree(a.y, b.y, input.y))
        val distance = prior.distance(measured)
        // Alternating outliers can dominate a three-frame median. Confirm large shifts in adjacent frames.
        if (distance > .09f && (prior.distance(b) < .055f || b.distance(input) > .085f)) return prior
        // A small intentional shift survives smoothing when three readings converge.
        val settled = a.distance(measured) <= .012f && b.distance(measured) <= .012f &&
            input.distance(measured) <= .012f
        val deadZone = if (settled) .009f + .008f * smoothing else .012f + .026f * smoothing
        if (distance <= deadZone) return prior
        val tau = (42f + 275f * smoothing) / (1f + 18f * distance)
        val alpha = 1f - exp(-elapsed.coerceIn(12, 150) / tau)
        val gain = ((distance - deadZone) / deadZone).coerceAtMost(1f)
        return prior.lerp(measured, alpha * gain).also { position = it }
    }
}

class DwellGate {
    data class Result(val progress: Float, val fire: Boolean)

    private var key: Any? = null
    private var anchor: Point? = null
    private var since = 0L
    private var last = 0L
    private var activatedAt: Point? = null
    private var releaseRadius = 0f

    fun clear() {
        interrupt()
        activatedAt = null
    }

    fun interrupt() {
        key = null
        anchor = null
        last = 0
    }

    fun update(target: Any, position: Point, time: Long, dwellMs: Int, radius: Float): Result {
        activatedAt?.let {
            if (it.distance(position) <= releaseRadius) return Result(0f, false)
            activatedAt = null
        }
        val oldAnchor = anchor
        if (key != target || oldAnchor == null || time - last > 350 || oldAnchor.distance(position) > radius) {
            key = target
            anchor = position
            since = time
        }
        last = time
        val progress = ((time - since).toFloat() / dwellMs).coerceIn(0f, 1f)
        if (progress < 1f) return Result(progress, false)
        activatedAt = position
        releaseRadius = radius * 1.25f
        interrupt()
        return Result(1f, true)
    }
}
