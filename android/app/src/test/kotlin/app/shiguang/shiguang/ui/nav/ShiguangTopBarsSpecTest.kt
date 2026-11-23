package app.shiguang.shiguang.ui.nav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 壳层恒驻顶栏键映射的对拍矩阵（C 方案 2026-11-24 拍板；纯 JVM）。
 * C 方案消除「切换在跳」的根基 = TopAppBar 恒挂载 + 内容按路由键纯 fade 切换 +
 * 删条件 statusBars padding——本测试钉住三件事：
 * ① route → 键/语义/标题逐条对拍（含参数化路由形式的前缀命中）；
 * ② 主三 Tab 无导航钮、子路由统一 BACK、Update 独占 CLOSE（关闭语义平移）；
 * ③ 首帧空路由回落 Today 形态、未知路由保守回落无标题 TAB。
 */
class ShiguangTopBarsSpecTest {

    private fun route(name: String) = "app.shiguang.shiguang.ui.nav.ShiguangRoute.$name"

    @Test
    fun `主三 Tab 无导航钮且回落正确标题`() {
        for ((name, title) in listOf("Today" to "日程", "Plans" to "清单", "Settings" to "设置")) {
            val spec = ShiguangTopBars.resolve(route(name))
            assertEquals(name, spec.key)
            assertEquals(ShellTopBarKind.TAB, spec.kind)
            assertEquals(title, spec.title)
        }
    }

    @Test
    fun `全部层级子路由映射为 BACK 语义且标题逐条对拍`() {
        val expected = mapOf(
            "PlanDetail" to "计划详情",
            "PlanBackground" to "背景",
            "PlanFacts" to "随行凭证",
            "RhythmSettings" to "一周节奏",
            "ExceptionsSettings" to "假期与出行",
            "PrefsSettings" to "排程偏好",
            "McpDebug" to "MCP 服务",
            "Account" to "协同账号",
            "CollabScan" to "扫一扫建联",
            "CollabFriends" to "好友",
            "CollabMemberCalendar" to "协同日程",
            "CollabDecisionMatrix" to "决策",
            "CollabComposeBundle" to "发起协同",
            "CollabAuditTimeline" to "时间轴",
            "CollabMyQr" to "我的名片",
            "CollabSafetyNumber" to "核对安全码",
            "CollabCanvas" to "排期画板",
        )
        for ((name, title) in expected) {
            val spec = ShiguangTopBars.resolve(route(name))
            assertEquals(name, spec.key)
            assertEquals(ShellTopBarKind.BACK, spec.kind)
            assertEquals(title, spec.title)
        }
    }

    @Test
    fun `Update 独占 CLOSE 关闭语义`() {
        val spec = ShiguangTopBars.resolve(route("Update"))
        assertEquals(ShellTopBarKind.CLOSE, spec.kind)
        assertEquals("更新", spec.title)
    }

    @Test
    fun `首帧空路由回落 Today 大标题形态`() {
        for (raw in listOf<String?>(null, "")) {
            val spec = ShiguangTopBars.resolve(raw)
            assertEquals(ShellTopBarKind.TAB, spec.kind)
            assertEquals("日程", spec.title)
        }
    }

    @Test
    fun `参数化路由形式按主名前缀命中`() {
        // type-safe destination.route 应为 qualifiedName；防御参数段变体仍按主名前缀命中
        val spec = ShiguangTopBars.resolve(route("PlanDetail") + "/{planId}")
        assertEquals(ShellTopBarKind.BACK, spec.kind)
        assertEquals("计划详情", spec.title)
    }

    @Test
    fun `未知路由保守回落无标题 TAB 不猜返回键`() {
        val spec = ShiguangTopBars.resolve("app.shiguang.shiguang.ui.nav.ShiguangRoute.Unknown")
        assertEquals(ShellTopBarKind.TAB, spec.kind)
        assertEquals("", spec.title)
    }

    @Test
    fun `21 条路由全部可解析且键不冲突`() {
        val routes = listOf(
            "Onboarding", "Today", "Plans", "Settings",
            "PlanDetail", "PlanBackground", "PlanFacts",
            "McpDebug", "ExceptionsSettings", "RhythmSettings", "PrefsSettings", "Update",
            "Account",
            "CollabAuditTimeline", "CollabCanvas", "CollabComposeBundle", "CollabDecisionMatrix",
            "CollabFriends", "CollabMemberCalendar", "CollabMyQr", "CollabSafetyNumber", "CollabScan",
        )
        val keys = routes.map { ShiguangTopBars.resolve(route(it)).key }
        assertEquals(keys.size, keys.toSet().size, "resolve 键必须一一对应（AnimatedContent targetState 依据）")
        assertTrue(keys.none { it.isEmpty() })
    }
}
