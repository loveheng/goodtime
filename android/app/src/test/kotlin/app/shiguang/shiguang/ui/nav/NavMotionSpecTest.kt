package app.shiguang.shiguang.ui.nav

import app.shiguang.core.tokens.StMotion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 导航转场语义决策的对拍矩阵（hci-optimization，ui-design §3.3）。
 * 位移恒由 target 执行（顺应 NavHost「进入页恒在顶层」）；方向由 isPop 显式给出，
 * 不依赖栈驻留历史——这是消除 navigateTab push/pop 摇摆的核心回归钉。
 */
class NavMotionSpecTest {

    @Test
    fun `tab to tab is crossfade with zero travel`() {
        val spec = ShiguangNavMotion.resolve(ShiguangRoute.Today, ShiguangRoute.Plans, isPop = false)
        assertEquals(NavKind.TAB_CROSSFADE, spec.kind)
        assertEquals(StMotion.navTabFadeMs, spec.durationMs)
        assertEquals(0f, spec.targetSlideFraction)
        assertEquals(TargetSlide.NONE, spec.targetSlide)
        assertEquals(0f, spec.initialAlpha)
        assertFalse(spec.isPredictive)
    }

    @Test
    fun `tab to child is push from right with dim exit`() {
        val spec = ShiguangNavMotion.resolve(ShiguangRoute.Plans, ShiguangRoute.PlanDetail("p1"), isPop = false)
        assertEquals(NavKind.PUSH, spec.kind)
        assertEquals(StMotion.navPushMs, spec.durationMs)
        assertEquals(StMotion.navPushSlideFraction, spec.targetSlideFraction)
        assertEquals(TargetSlide.FROM_RIGHT, spec.targetSlide)
        assertEquals(StMotion.navOutgoingAlphaDim, spec.initialAlpha)
    }

    @Test
    fun `child back to tab is pop from left`() {
        val spec = ShiguangNavMotion.resolve(ShiguangRoute.PlanDetail("p1"), ShiguangRoute.Plans, isPop = true)
        assertEquals(NavKind.POP, spec.kind)
        assertEquals(TargetSlide.FROM_LEFT, spec.targetSlide)
        assertEquals(StMotion.navPushSlideFraction, spec.targetSlideFraction)
    }

    @Test
    fun `direction derived from isPop not stack residency`() {
        val push = ShiguangNavMotion.resolve(ShiguangRoute.Today, ShiguangRoute.CollabScan, isPop = false)
        val pop = ShiguangNavMotion.resolve(ShiguangRoute.CollabScan, ShiguangRoute.Today, isPop = true)
        assertEquals(TargetSlide.FROM_RIGHT, push.targetSlide)
        assertEquals(TargetSlide.FROM_LEFT, pop.targetSlide)
    }

    @Test
    fun `predictive pop is cover-style zero alpha with settle duration and short travel`() {
        val spec = ShiguangNavMotion.resolve(
            from = ShiguangRoute.PlanDetail("p1"),
            to = ShiguangRoute.Plans,
            isPop = true,
            isPredictive = true,
        )
        assertEquals(NavKind.POP, spec.kind)
        assertEquals(StMotion.navPredictiveSettleMs, spec.durationMs)
        assertEquals(StMotion.navPredictiveSlideFraction, spec.targetSlideFraction)
        // 覆盖式零 alpha（2026-11-23 拍板）：目标页不透明滑入覆盖静止原页，两页均不做 fade。
        assertFalse(spec.targetFadeIn)
        assertFalse(spec.initialFadeOut)
        assertTrue(spec.isPredictive)
    }

    @Test
    fun `reduced motion removes travel but keeps fade`() {
        val push = ShiguangNavMotion.resolve(
            from = ShiguangRoute.Today,
            to = ShiguangRoute.CollabScan,
            isPop = false,
            reducedMotion = true,
        )
        assertEquals(0f, push.targetSlideFraction)
        assertEquals(TargetSlide.NONE, push.targetSlide)
        assertTrue(push.targetFadeIn)
        assertTrue(push.initialFadeOut)
        assertTrue(push.reducedMotion)
    }

    @Test
    fun `tab detection covers exactly three top level routes`() {
        assertTrue(ShiguangNavMotion.isTab(ShiguangRoute.Today))
        assertTrue(ShiguangNavMotion.isTab(ShiguangRoute.Plans))
        assertTrue(ShiguangNavMotion.isTab(ShiguangRoute.Settings))
        assertFalse(ShiguangNavMotion.isTab(ShiguangRoute.PlanDetail("p1")))
        assertFalse(ShiguangNavMotion.isTab(ShiguangRoute.CollabMemberCalendar))
    }
}
