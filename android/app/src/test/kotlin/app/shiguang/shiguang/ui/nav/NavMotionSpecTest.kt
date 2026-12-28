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
    fun `tab to tab is sequential fade with zero travel`() {
        val spec = ShiguangNavMotion.resolve(ShiguangRoute.Settings, ShiguangRoute.Today, isPop = false)
        assertEquals(NavKind.TAB_CROSSFADE, spec.kind)
        assertEquals(StMotion.navTabFadeMs, spec.durationMs)
        assertEquals(0f, spec.targetSlideFraction)
        assertEquals(TargetSlide.NONE, spec.targetSlide)
        assertEquals(0f, spec.initialAlpha)
        assertFalse(spec.isPredictive)
        // 顺序淡变：旧页先淡出半程、新页后淡入半程，两页前景零时间重叠——消「设置→日程」过渡残影。
        val half = StMotion.navTabFadeMs / 2
        assertEquals(half, spec.fadeDurationMs)
        assertEquals(StMotion.navTabFadeMs - half, spec.enterDelayMs)
        assertTrue(spec.targetFadeIn)
        assertTrue(spec.initialFadeOut)
    }

    @Test
    fun `push and pop have no enter delay and full fade duration`() {
        val push = ShiguangNavMotion.resolve(ShiguangRoute.Today, ShiguangRoute.PlanDetail("p1"), isPop = false)
        val pop = ShiguangNavMotion.resolve(ShiguangRoute.PlanDetail("p1"), ShiguangRoute.Today, isPop = true)
        for (spec in listOf(push, pop)) {
            assertEquals(0, spec.enterDelayMs)
            assertEquals(StMotion.navPushMs, spec.fadeDurationMs)
        }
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

    // ── 前景零叠影不变量 · 全组合矩阵（系统性防「残影」的核心回归钉）──

    @Test
    fun `every transition combo satisfies foreground no-overlap invariant`() {
        val froms = listOf(
            ShiguangRoute.Today, ShiguangRoute.Plans, ShiguangRoute.Settings,
            ShiguangRoute.PlanDetail("p1"), ShiguangRoute.CollabScan,
        )
        val tos = listOf(
            ShiguangRoute.Today, ShiguangRoute.Settings,
            ShiguangRoute.PlanDetail("p1"), ShiguangRoute.CollabScan,
        )
        var checked = 0
        for (from in froms) for (to in tos)
            for (isPop in listOf(false, true))
                for (isPredictive in listOf(false, true))
                    for (reduced in listOf(false, true)) {
                        val spec = ShiguangNavMotion.resolve(
                            from = from, to = to, isPop = isPop,
                            isPredictive = isPredictive, reducedMotion = reduced,
                        )
                        val guard = spec.overlapGuard()
                        assertTrue(guard != OverlapGuard.NONE,
                            "违反前景零叠影不变量: from=$from to=$to pop=$isPop pred=$isPredictive red=$reduced spec=$spec")
                        // 按语义分派到唯一合法保障，杜绝「靠肉眼猜有没有叠影」
                        val expected = when {
                            reduced -> OverlapGuard.SNAP
                            isPredictive -> OverlapGuard.ZERO_ALPHA_COVER
                            spec.kind == NavKind.TAB_CROSSFADE -> OverlapGuard.SEQUENTIAL_FADE
                            else -> OverlapGuard.TARGET_COVER
                        }
                        assertEquals(expected, guard,
                            "保障方式不符: from=$from to=$to pop=$isPop pred=$isPredictive")
                        checked++
                    }
        assertEquals(5 * 4 * 2 * 2 * 2, checked)
    }

    @Test
    fun `legacy simultaneous crossfade is rejected by invariant`() {
        // 反例钉：2026-12-28 前 Tab 走「同时淡入淡出」（enterDelay=0, initialAlpha=0），
        // 真机实证双页前景叠印（墨量 0.1204 > 两页各自 0.0575/0.0773）。
        // 把顺序淡变改回同时淡变即命中 NONE——证明不变量能机械挡住历史缺陷。
        val legacyCrossfade = ShiguangNavMotion.resolve(
            ShiguangRoute.Settings, ShiguangRoute.Today, isPop = false,
        ).copy(enterDelayMs = 0)
        assertEquals(OverlapGuard.NONE, legacyCrossfade.overlapGuard())
    }

    @Test
    fun `top bar fade duration follows content transition semantics`() {
        // 回归钉（2026-12-28 修跨族 PUSH/POP 顶栏残影）：顶栏淡变总时长须跟随内容转场——
        // Tab 平级 120ms（navTabFadeMs）/ 层级子路由 220ms（navPushMs）。旧版写死 120ms
        // 致 PUSH/POP 内容 220ms 时顶栏先完事、旧标题残留残像（真机 f04 帧实证）。
        // 撤改（如顶栏回退写死 navTitleFadeMs 或 PUSH/POP 误用 Tab 时长）即红。
        assertEquals(StMotion.navTitleFadeMs, ShiguangNavMotion.topBarFadeMs(isTabLevel = true))
        assertEquals(StMotion.navPushMs, ShiguangNavMotion.topBarFadeMs(isTabLevel = false))
        // 两档均顺序淡变：半程淡出+半程淡入，总时长=两半程之和（零时间重叠不叠印）
        assertEquals(StMotion.navTitleFadeMs, ShiguangNavMotion.topBarFadeMs(true) / 2 * 2)
        assertEquals(StMotion.navPushMs, ShiguangNavMotion.topBarFadeMs(false) / 2 * 2)
    }
}
