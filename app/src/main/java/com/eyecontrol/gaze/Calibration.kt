package com.eyecontrol.gaze

import kotlin.math.abs

class Calibration(private val startedAt: Long) {
    val points = listOf(
        Point(.50f, .50f), Point(.12f, .13f), Point(.88f, .13f),
        Point(.88f, .86f), Point(.12f, .86f), Point(.50f, .14f),
        Point(.87f, .50f), Point(.49f, .86f), Point(.13f, .50f),
        Point(.70f, .32f), Point(.30f, .69f), Point(.32f, .33f),
        Point(.70f, .70f),
    )
    private val groups = mutableListOf<Pair<Point, List<GazeSample>>>()
    private val samples = mutableListOf<GazeSample>()
    private var targetAt = startedAt
    var index = 0
        private set
    var progress = 0f
        private set

    val complete get() = index >= points.size
    fun expired(now: Long) = now - startedAt > 95_000
    fun fit() = GazeProfile.train(groups)

    fun interrupt() {
        samples.clear()
        progress = 0f
    }

    fun sample(sample: GazeSample) {
        if (complete || sample.at < targetAt + 650) return
        val last = samples.lastOrNull()
        if (last != null && sample.at - last.at > 330) samples.clear()
        samples.add(sample)
        if (samples.size >= 6) {
            val start = irisMedian(samples.take(3))
            val tail = samples.takeLast(3)
            val end = irisMedian(tail)
            if (abs(start.x - end.x) > .032f || abs(start.y - end.y) > .024f) {
                samples.clear()
                samples.addAll(tail)
            }
        }
        val elapsed = sample.at - samples.first().at
        progress = (elapsed / 800f).coerceIn(0f, 1f)
        if (elapsed < 800 || samples.size < 6) return
        groups.add(points[index] to samples.toList())
        samples.clear()
        progress = 0f
        index++
        targetAt = sample.at
    }
}
