package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.usecase.CostMixSegment
import java.math.BigDecimal
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepaymentGaugeCalculatorTest {

    private fun segment(
        meterId: Long,
        medium: UtilityMedium,
        costEur: String,
        name: String = medium.name,
    ): CostMixSegment = CostMixSegment(
        meterId = meterId,
        supplyPointId = meterId * 10L,
        meterName = name,
        medium = medium,
        projectedNetCostEur = BigDecimal(costEur),
        shareFraction = 0f, // Calculator derives exact shares from projectedNetCostEur
    )

    private fun assertGeometryInvariants(model: PrepaymentGaugeModel) {
        assertTrue("filledSweepDeg must be >= 0", model.filledSweepDeg >= 0f)
        assertTrue(
            "filledSweepDeg (${model.filledSweepDeg}) must not exceed totalSweepDeg (${model.totalSweepDeg})",
            model.filledSweepDeg <= model.totalSweepDeg + 1e-3f,
        )
        for (i in model.segments.indices) {
            val seg = model.segments[i]
            assertTrue("Segment $i sweep must be strictly positive", seg.sweepAngleDeg > 0f)
            assertTrue(
                "Segment $i start (${seg.startAngleDeg}) must be >= startAngleDeg (${model.startAngleDeg})",
                seg.startAngleDeg >= model.startAngleDeg - 1e-3f,
            )
            val segEnd = seg.startAngleDeg + seg.sweepAngleDeg
            assertTrue(
                "Segment $i end ($segEnd) must not exceed filledEndAngleDeg (${model.filledEndAngleDeg})",
                segEnd <= model.filledEndAngleDeg + 1e-2f,
            )
            assertTrue(
                "Segment $i end ($segEnd) must not exceed endAngleDeg (${model.endAngleDeg})",
                segEnd <= model.endAngleDeg + 1e-2f,
            )
            if (i > 0) {
                val prev = model.segments[i - 1]
                val prevEnd = prev.startAngleDeg + prev.sweepAngleDeg
                assertTrue(
                    "Segment $i start (${seg.startAngleDeg}) must be >= previous end ($prevEnd)",
                    seg.startAngleDeg >= prevEnd - 1e-3f,
                )
            }
        }
    }

    @Test
    fun `single utility medium uses full filled sweep with zero inter-segment gap`() {
        val model = PrepaymentGaugeCalculator.compute(
            rawSegments = listOf(segment(1L, UtilityMedium.ELECTRICITY, "1200.00")),
            projectedCycleCostEur = BigDecimal("1200.00"),
            totalPrepaymentsEur = BigDecimal("1500.00"),
        )

        assertGeometryInvariants(model)
        assertFalse(model.isDeficit)
        assertFalse(model.isFallbackMixMode)
        assertEquals(80, model.utilizationPercent)
        assertEquals(1, model.segments.size)

        val expectedSweep = 260f * 0.8f
        assertEquals(expectedSweep, model.filledSweepDeg, 0.05f)
        assertEquals(140f, model.segments[0].startAngleDeg, 0.01f)
        assertEquals(expectedSweep, model.segments[0].sweepAngleDeg, 0.05f)
        assertEquals(100, model.segments[0].sharePercent)
    }

    @Test
    fun `four mediums with credit buffer preserve round-cap gap and exact 91 percent utilization`() {
        val model = PrepaymentGaugeCalculator.compute(
            rawSegments = listOf(
                segment(1L, UtilityMedium.HEAT, "3100.00"),
                segment(2L, UtilityMedium.ELECTRICITY, "1700.00"),
                segment(3L, UtilityMedium.WATER, "812.78"),
                segment(4L, UtilityMedium.GAS, "500.00"),
            ),
            projectedCycleCostEur = BigDecimal("6112.78"),
            totalPrepaymentsEur = BigDecimal("6688.56"),
        )

        assertGeometryInvariants(model)
        assertFalse(model.isDeficit)
        assertFalse(model.isFallbackMixMode)
        assertEquals(91, model.utilizationPercent)
        assertEquals(4, model.segments.size)
        assertEquals(
            listOf(UtilityMedium.HEAT, UtilityMedium.ELECTRICITY, UtilityMedium.WATER, UtilityMedium.GAS),
            model.segments.map { it.medium },
        )

        // Verify adjacent gaps incorporate 2 * capOverhangDeg + visualGapDeg so round caps never overlap.
        val radius = (PrepaymentGaugeCalculator.DEFAULT_ARC_DIAMETER_DP - PrepaymentGaugeCalculator.DEFAULT_STROKE_WIDTH_DP) * 0.5f
        val capOverhangDeg = ((PrepaymentGaugeCalculator.DEFAULT_STROKE_WIDTH_DP * 0.5f) / radius * (180.0 / PI)).toFloat()
        val expectedGap = (2f * capOverhangDeg) + PrepaymentGaugeCalculator.DEFAULT_VISUAL_GAP_DEG

        for (i in 1 until model.segments.size) {
            val prevEnd = model.segments[i - 1].startAngleDeg + model.segments[i - 1].sweepAngleDeg
            val actualGap = model.segments[i].startAngleDeg - prevEnd
            assertEquals("Round-cap-aware gap between segment ${i - 1} and $i", expectedGap, actualGap, 0.05f)
        }

        val last = model.segments.last()
        assertEquals(model.filledEndAngleDeg, last.startAngleDeg + last.sweepAngleDeg, 0.05f)
    }

    @Test
    fun `multiple meters of same medium are aggregated into one unique medium segment`() {
        val model = PrepaymentGaugeCalculator.compute(
            rawSegments = listOf(
                segment(1L, UtilityMedium.WATER, "300.00", "Cold Water"),
                segment(2L, UtilityMedium.WATER, "200.00", "Garden Water"),
                segment(3L, UtilityMedium.ELECTRICITY, "1000.00", "Home Electricity"),
                segment(4L, UtilityMedium.ELECTRICITY, "500.00", "Garage Electricity"),
            ),
            projectedCycleCostEur = BigDecimal("2000.00"),
            totalPrepaymentsEur = BigDecimal("2500.00"),
        )

        assertGeometryInvariants(model)
        assertEquals(2, model.segments.size)
        assertEquals(UtilityMedium.ELECTRICITY, model.segments[0].medium)
        assertEquals(BigDecimal("1500.00"), model.segments[0].projectedNetCostEur)
        assertEquals(2, model.segments[0].meterCount)
        assertEquals(75, model.segments[0].sharePercent)

        assertEquals(UtilityMedium.WATER, model.segments[1].medium)
        assertEquals(BigDecimal("500.00"), model.segments[1].projectedNetCostEur)
        assertEquals(2, model.segments[1].meterCount)
        assertEquals(25, model.segments[1].sharePercent)
    }

    @Test
    fun `deficit above 100 percent caps arc cleanly at 260 degrees and reports exact over-budget percentage`() {
        val model = PrepaymentGaugeCalculator.compute(
            rawSegments = listOf(
                segment(1L, UtilityMedium.GAS, "1800.00"),
                segment(2L, UtilityMedium.ELECTRICITY, "900.00"),
            ),
            projectedCycleCostEur = BigDecimal("2700.00"),
            totalPrepaymentsEur = BigDecimal("2500.00"),
        )

        assertGeometryInvariants(model)
        assertTrue(model.isDeficit)
        assertFalse(model.isFallbackMixMode)
        assertEquals(108, model.utilizationPercent)
        assertEquals(260f, model.filledSweepDeg, 0.01f)
        assertEquals(400f, model.filledEndAngleDeg, 0.01f)
        val last = model.segments.last()
        assertEquals(400f, last.startAngleDeg + last.sweepAngleDeg, 0.05f)
    }

    @Test
    fun `zero prepayments falls back to 100 percent cost-mix arc without division by zero`() {
        val model = PrepaymentGaugeCalculator.compute(
            rawSegments = listOf(
                segment(1L, UtilityMedium.HEAT, "2400.00"),
                segment(2L, UtilityMedium.ELECTRICITY, "1200.00"),
                segment(3L, UtilityMedium.WATER, "400.00"),
            ),
            projectedCycleCostEur = BigDecimal("4000.00"),
            totalPrepaymentsEur = BigDecimal.ZERO,
        )

        assertGeometryInvariants(model)
        assertFalse(model.isDeficit)
        assertTrue(model.isFallbackMixMode)
        assertNull(model.utilizationPercent)
        assertEquals(260f, model.filledSweepDeg, 0.01f)
        assertEquals(3, model.segments.size)
        assertEquals(60, model.segments[0].sharePercent)
        assertEquals(30, model.segments[1].sharePercent)
        assertEquals(10, model.segments[2].sharePercent)
    }

    @Test
    fun `mini segment below 1 percent keeps positive minimum sweep without overflowing 260 degrees`() {
        val model = PrepaymentGaugeCalculator.compute(
            rawSegments = listOf(
                segment(1L, UtilityMedium.HEAT, "5000.00"),
                segment(2L, UtilityMedium.ELECTRICITY, "1000.00"),
                segment(3L, UtilityMedium.WATER, "25.00"), // ~0.41% share
            ),
            projectedCycleCostEur = BigDecimal("6025.00"),
            totalPrepaymentsEur = BigDecimal("6500.00"),
        )

        assertGeometryInvariants(model)
        assertEquals(3, model.segments.size)
        val mini = model.segments.last()
        assertEquals(UtilityMedium.WATER, mini.medium)
        assertTrue(
            "Mini segment sweep (${mini.sweepAngleDeg}) must stay >= min floor",
            mini.sweepAngleDeg >= PrepaymentGaugeCalculator.DEFAULT_MIN_SEGMENT_SWEEP_DEG - 0.05f,
        )
        assertEquals(model.filledEndAngleDeg, mini.startAngleDeg + mini.sweepAngleDeg, 0.05f)
    }

    @Test
    fun `very low total utilization where filled sweep is smaller than nominal gaps never produces negative sweeps or overflow`() {
        // 3% utilization across 3 mediums -> filledSweepDeg = 7.8 deg, whereas 2 nominal gaps would be ~24 deg.
        val model = PrepaymentGaugeCalculator.compute(
            rawSegments = listOf(
                segment(1L, UtilityMedium.ELECTRICITY, "45.00"),
                segment(2L, UtilityMedium.GAS, "30.00"),
                segment(3L, UtilityMedium.WATER, "15.00"),
            ),
            projectedCycleCostEur = BigDecimal("90.00"),
            totalPrepaymentsEur = BigDecimal("3000.00"),
        )

        assertGeometryInvariants(model)
        assertFalse(model.isDeficit)
        assertEquals(3, model.utilizationPercent)
        assertEquals(3, model.segments.size)
        assertEquals(7.8f, model.filledSweepDeg, 0.05f)

        model.segments.forEach { seg ->
            assertTrue("Sweep must remain positive under tight budget", seg.sweepAngleDeg > 0f)
        }
        val last = model.segments.last()
        assertEquals(model.filledEndAngleDeg, last.startAngleDeg + last.sweepAngleDeg, 0.05f)
    }

    @Test
    fun `zero or negative projected net cost produces empty segments and 0 percent utilization`() {
        val model = PrepaymentGaugeCalculator.compute(
            rawSegments = emptyList(),
            projectedCycleCostEur = BigDecimal("-150.00"),
            totalPrepaymentsEur = BigDecimal("1200.00"),
        )

        assertGeometryInvariants(model)
        assertFalse(model.isDeficit)
        assertFalse(model.isFallbackMixMode)
        assertEquals(0, model.utilizationPercent)
        assertEquals(0f, model.filledSweepDeg, 0.001f)
        assertTrue(model.segments.isEmpty())
    }
}
