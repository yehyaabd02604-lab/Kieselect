package com.abdalrhman.watchcompanion

/**
 * فلتر الخطوات: بيمنع حساب هزّة العربية كخطوات.
 *
 * 3 قواعد:
 * 1. وانت راكب (IN_VEHICLE) أي خطوات بتتشال.
 * 2. الخطوات بتستنى [holdMs] قبل ما تتحسب. لو اكتشفنا إنك راكب
 *    خلال الوقت ده، بتتشال، لأن Activity Recognition بيتأخر شوية
 *    قبل ما يعرف إنك ركبت.
 * 3. أي "مشوار" أقل من [minWalkSteps] خطوة متتالية بيتشال، لأن
 *    هزّة الطريق بتطلع خطوات متفرقة مش مشي منتظم.
 *
 * الكلاس ده Kotlin عادي من غير أندرويد، فنفس المنطق ينفع ينتقل
 * بعدين للسيستم بتاع الساعة.
 */
class StepFilter(
    private val holdMs: Long = 60_000,
    private val vehicleLookbackMs: Long = 120_000,
    private val minWalkSteps: Int = 10,
    private val walkGapMs: Long = 15_000,
) {
    data class Chunk(val startMs: Long, val endMs: Long, val steps: Int)

    /** بيتنادى لما خطوات تتأكد: (عدد، بداية، نهاية) */
    var onCommitted: (steps: Int, startMs: Long, endMs: Long) -> Unit = { _, _, _ -> }

    /** بيتنادى لما خطوات تتشال */
    var onRejected: (steps: Int) -> Unit = { }

    var inVehicle: Boolean = false
        private set

    private val pending = ArrayDeque<Chunk>()
    private var lastRawEventMs: Long? = null
    private var lastCommittedEndMs: Long = Long.MIN_VALUE

    fun onRawSteps(delta: Int, nowMs: Long) {
        if (delta <= 0) return
        val start = lastRawEventMs?.takeIf { it < nowMs && nowMs - it <= walkGapMs }
            ?: (nowMs - 1_000)
        lastRawEventMs = nowMs

        if (inVehicle) {
            onRejected(delta)
            return
        }
        pending.addLast(Chunk(start, nowMs, delta))
        tick(nowMs)
    }

    /** [atMs] = الوقت اللي Activity Recognition قال إنك ركبت فيه */
    fun onVehicleEnter(atMs: Long) {
        inVehicle = true
        val cutoff = atMs - vehicleLookbackMs
        var dropped = 0
        val keep = pending.filter { chunk ->
            val drop = chunk.endMs >= cutoff
            if (drop) dropped += chunk.steps
            !drop
        }
        pending.clear()
        pending.addAll(keep)
        if (dropped > 0) onRejected(dropped)
    }

    fun onVehicleExit() {
        inVehicle = false
    }

    /** لازم يتنادى كل كام ثانية عشان الخطوات اللي استنت تتحسب */
    fun tick(nowMs: Long) {
        if (pending.isEmpty()) return

        // نقسّم الخطوات المستنية لمشاوير: فرق أكبر من walkGapMs = مشوار جديد
        val walks = mutableListOf<MutableList<Chunk>>()
        for (chunk in pending) {
            val current = walks.lastOrNull()
            if (current == null || chunk.startMs - current.last().endMs > walkGapMs) {
                walks.add(mutableListOf(chunk))
            } else {
                current.add(chunk)
            }
        }

        val stillPending = mutableListOf<Chunk>()
        for (walk in walks) {
            val total = walk.sumOf { it.steps }
            // مشوار بيكمّل مشي اتحسب قبل كده = مقبول حتى لو قصير
            val continuesCommitted = lastCommittedEndMs != Long.MIN_VALUE &&
                walk.first().startMs - lastCommittedEndMs <= walkGapMs
            val ended = nowMs - walk.last().endMs > walkGapMs
            val accepted = total >= minWalkSteps || continuesCommitted

            if (accepted) {
                // نحسب اللي عدّى عليه holdMs بس، والباقي يستنى
                for (chunk in walk) {
                    if (nowMs - chunk.endMs >= holdMs) {
                        onCommitted(chunk.steps, chunk.startMs, chunk.endMs)
                        lastCommittedEndMs = maxOf(lastCommittedEndMs, chunk.endMs)
                    } else {
                        stillPending.add(chunk)
                    }
                }
            } else if (ended) {
                onRejected(total)
            } else {
                stillPending.addAll(walk)
            }
        }
        pending.clear()
        pending.addAll(stillPending)
    }

    fun pendingSteps(): Int = pending.sumOf { it.steps }
}
