package com.abdalrhman.watchcompanion

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class StepFilterTest {
    private lateinit var filter: StepFilter
    private var committed = 0
    private var rejected = 0

    @Before
    fun setUp() {
        filter = StepFilter()
        committed = 0
        rejected = 0
        filter.onCommitted = { steps, _, _ -> committed += steps }
        filter.onRejected = { steps -> rejected += steps }
    }

    /** مشي عادي: خطوتين كل ثانية لمدة دقيقة */
    private fun walk(fromMs: Long, seconds: Int): Long {
        var t = fromMs
        repeat(seconds) {
            t += 1_000
            filter.onRawSteps(2, t)
        }
        return t
    }

    @Test
    fun normalWalkIsCounted() {
        val end = walk(0, 60)
        filter.tick(end + 61_000)
        assertEquals(120, committed)
        assertEquals(0, rejected)
    }

    @Test
    fun scatteredBumpsAreRejected() {
        // هزّات متفرقة: 3 خطوات كل 30 ثانية
        var t = 0L
        repeat(10) {
            t += 30_000
            filter.onRawSteps(3, t)
            filter.tick(t)
        }
        filter.tick(t + 120_000)
        assertEquals(0, committed)
        assertEquals(30, rejected)
    }

    @Test
    fun stepsInVehicleAreRejected() {
        filter.onVehicleEnter(0)
        walk(0, 30)
        filter.tick(200_000)
        assertEquals(0, committed)
        assertEquals(60, rejected)
    }

    @Test
    fun stepsJustBeforeVehicleDetectionAreRejected() {
        // العربية بتهز، وActivity Recognition اكتشف بعد 40 ثانية
        val end = walk(0, 40)
        filter.onVehicleEnter(end)
        filter.tick(end + 200_000)
        assertEquals(0, committed)
        assertEquals(80, rejected)
    }

    @Test
    fun walkingAfterVehicleExitCountsAgain() {
        filter.onVehicleEnter(0)
        walk(0, 10)
        filter.onVehicleExit()
        val end = walk(100_000, 30)
        filter.tick(end + 61_000)
        assertEquals(60, committed)
        assertEquals(20, rejected)
    }

    @Test
    fun shortTailOfLongWalkIsKept() {
        // مشي دقيقتين: أول دقيقة بتتحسب والتانية لسه مستنية
        val end = walk(0, 120)
        // 3 خطوات بعد 10 ثواني: كمالة لنفس المشي
        filter.onRawSteps(3, end + 10_000)
        filter.tick(end + 200_000)
        assertEquals(243, committed)
        assertEquals(0, rejected)
    }
}
