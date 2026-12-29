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
    fun `tab to tab is cover-style zero alpha with short travel`() {
        val spec = ShiguangNavMotion.resolve(ShiguangRoute.Settings, ShiguangRoute.Today, isPop = false)
        assertEquals(NavKind.TAB_COVER, spec.kind)
        assertEquals(StMotion.navTabCoverMs, spec.durationMs)
        assertEquals(StMotion.navTabCoverSlideFraction, spec.targetSlideFraction)
        assertEquals(TargetSlide.FROM_RIGHT, spec.targetSlide)
        assertEquals(0f, spec.initialAlpha)
        assertFalse(spec.isPredictive)
        // 覆盖式零 alpha（2026-12-28 二次拍板）：新页不透明自右滑入盖住旧页、旧页原地静止，
        // 两页均不做 fade——任意帧仅一页可见，前景零叠印从机制上根除「设置→日程」残影。
        // 推翻同日上午顺序淡变：每页各 60ms 半透明期在浅色低对比度下卡片轮廓肉眼可察。
        assertEquals(0, spec.enterDelayMs)
        assertFalse(spec.targetFadeIn)
        assertFalse(spec.initialFadeOut)
    }

    @Test
    fun `push and pop have no enter delay and full fade duration`() {
        val push = ShiguangNavMotion.resolve(ShiguangRoute.Today, ShiguangRoute.PlanDetail("p1"), isPop = false)
        val pop = ShiguangNavMotion.resolve(ShiguangRoute.PlanDetail("p1"), ShiguangRoute.Today, isPop = true)
        for (spec in listOf(push, pop)) {
            assertEquals(0, spec.enterDelayMs)
            assertEquals(StMotion.navPushMs, spec.durationMs)
            // Push/Pop 保留 fade（dim exit）：fadeDurationMs 与 durationMs 等长（Tab 覆盖式才归零）
            assertEquals(spec.durationMs, spec.fadeDurationMs)
            assertTrue(spec.targetFadeIn)
            assertTrue(spec.initialFadeOut)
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
        // Tab 覆盖式降级（2026-12-28 二次拍板）：去位移保淡变——Tab 也走零位移 fade
        val tab = ShiguangNavMotion.resolve(
            from = ShiguangRoute.Settings,
            to = ShiguangRoute.Today,
            isPop = false,
            reducedMotion = true,
        )
        assertEquals(0f, tab.targetSlideFraction)
        assertEquals(TargetSlide.NONE, tab.targetSlide)
        assertTrue(tab.targetFadeIn)
        assertTrue(tab.initialFadeOut)
        assertTrue(tab.reducedMotion)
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
                        //（2026-12-28 二次拍板：Tab 改覆盖式，SEQUENTIAL_FADE 判据已退役）
                        val expected = when {
                            reduced -> OverlapGuard.SNAP
                            isPredictive -> OverlapGuard.ZERO_ALPHA_COVER
                            else -> OverlapGuard.TARGET_COVER
                        }
                        assertEquals(expected, guard,
                            "保障方式不符: from=$from to=$to pop=$isPop pred=$isPredictive")
                        checked++
                    }
        assertEquals(5 * 4 * 2 * 2 * 2, checked)
    }

    @Test
    fun `legacy fade-only transitions are rejected by invariant`() {
        // 反例钉一：2026-12-28 前 Tab 走「同时淡入淡出」（Crossfade，零位移+双 fade），
        // 真机实证双页前景叠印（墨量 0.1204 > 两页各自 0.0575/0.0773）。
        // 反例钉二：12-28 晨间「顺序淡变」版（零位移+双 fade 半程错峰，数学零时间重叠但
        // 每页各 60ms 半透明期）——浅色低对比度下卡片轮廓肉眼可察（真机连拍 c12/c14/c15
        // 帧双页文字叠印）。两者均零位移零 alpha 覆盖保障，改回任一形态即命中 NONE——
        // 不变量机械挡住全部历史缺陷（copy 须同时归零 targetSlide，否则覆盖式位移仍在）。
        val legacyCrossfade = ShiguangNavMotion.resolve(
            ShiguangRoute.Settings, ShiguangRoute.Today, isPop = false,
        ).copy(targetSlide = TargetSlide.NONE, targetSlideFraction = 0f,
            targetFadeIn = true, initialFadeOut = true, enterDelayMs = 0)
        assertEquals(OverlapGuard.NONE, legacyCrossfade.overlapGuard())
        val legacySequential = ShiguangNavMotion.resolve(
            ShiguangRoute.Settings, ShiguangRoute.Today, isPop = false,
        ).copy(targetSlide = TargetSlide.NONE, targetSlideFraction = 0f,
            targetFadeIn = true, initialFadeOut = true,
            fadeDurationMs = StMotion.navTabCoverMs / 2, enterDelayMs = StMotion.navTabCoverMs / 2)
        assertEquals(OverlapGuard.NONE, legacySequential.overlapGuard())
    }

    @Test
    fun `top bar fade duration follows content transition semantics`() {
        // 回归钉（2026-12-28 修跨族 PUSH/POP 顶栏残影）：顶栏淡变总时长须跟随内容转场——
        // Tab 平级 240ms（navTabCoverMs，2026-12-28 五次拍板内容 160→240 后同步）/ 层级子路由
        // 220ms（navPushMs）。旧版写死 120ms 致 PUSH/POP 内容 220ms 时顶栏先完事、旧标题残留
        // 残像（真机 f04 帧实证）。撤改（如顶栏回退写死 navTitleFadeMs 或 PUSH/POP 误用 Tab 时长）即红。
        assertEquals(StMotion.navTabCoverMs, ShiguangNavMotion.topBarFadeMs(isTabLevel = true))
        assertEquals(StMotion.navPushMs, ShiguangNavMotion.topBarFadeMs(isTabLevel = false))
        // 两档均顺序淡变：半程淡出+半程淡入，总时长=两半程之和（零时间重叠不叠印）
        assertEquals(StMotion.navTabCoverMs, ShiguangNavMotion.topBarFadeMs(true) / 2 * 2)
        assertEquals(StMotion.navPushMs, ShiguangNavMotion.topBarFadeMs(false) / 2 * 2)
    }
}
