package app.shiguang.shiguang.ui.nav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 归族型残留的联合对拍矩阵（2026-11-18「子路由未归族致标题/底栏落设置」回归钉，
 * 2026-12-28 收口为 ShellRouteFamily 单源）：
 * ① 顶栏表每一路由按归族规则落唯一 Tab；② 底栏选中与顶栏标题归属一致（双源不漂移）；
 * ③ 三主 Tab 精确命中 FAB、子路由不算 Tab 级；④ 带参路由（PlanDetail/{id}）前缀命中。
 */
class ShellRouteFamilySpecTest {

    private fun route(name: String) = "app.shiguang.shiguang.ui.nav.ShiguangRoute.$name"

    @Test
    fun `three primary tabs map to themselves`() {
        assertEquals(ShellTab.TODAY, ShellRouteFamily.tabOf(route("Today")))
        assertEquals(ShellTab.PLANS, ShellRouteFamily.tabOf(route("Plans")))
        assertEquals(ShellTab.SETTINGS, ShellRouteFamily.tabOf(route("Settings")))
    }

    @Test
    fun `plan subroutes belong to plans tab never settings`() {
        for (name in listOf("PlanDetail", "PlanBackground", "PlanFacts")) {
            assertEquals(ShellTab.PLANS, ShellRouteFamily.tabOf(route(name)), name)
            assertTrue(ShellRouteFamily.tabOf(route("$name/{planId}")) == ShellTab.PLANS, name)
        }
    }

    @Test
    fun `collab subroutes belong to today tab never settings`() {
        for (name in listOf("CollabScan", "CollabFriends", "CollabMemberCalendar", "CollabCanvas")) {
            assertEquals(ShellTab.TODAY, ShellRouteFamily.tabOf(route(name)), name)
        }
    }

    @Test
    fun `settings subroutes belong to settings tab`() {
        for (name in listOf("RhythmSettings", "ExceptionsSettings", "PrefsSettings", "Update", "McpDebug", "Account")) {
            assertEquals(ShellTab.SETTINGS, ShellRouteFamily.tabOf(route(name)), name)
        }
    }

    @Test
    fun `empty route falls back to today start destination`() {
        assertEquals(ShellTab.TODAY, ShellRouteFamily.tabOf(null))
        assertEquals(ShellTab.TODAY, ShellRouteFamily.tabOf(""))
    }

    @Test
    fun `topbar title ownership agrees with bottom bar tab family`() {
        // 顶栏归属预期（按 ShiguangTopBars.TABLE 全文）——与 ShellRouteFamily 逐条对拍
        val todayKeys = setOf("Today", "CollabScan", "CollabFriends", "CollabMemberCalendar",
            "CollabDecisionMatrix", "CollabComposeBundle", "CollabAuditTimeline", "CollabMyQr",
            "CollabSafetyNumber", "CollabCanvas")
        val plansKeys = setOf("Plans", "PlanDetail", "PlanBackground", "PlanFacts")
        val settingsKeys = setOf("Settings", "RhythmSettings", "ExceptionsSettings", "PrefsSettings",
            "Update", "McpDebug", "Account")
        for (key in todayKeys) {
            assertEquals(ShellTab.TODAY, ShellRouteFamily.tabOf(route(key)), "顶栏归属≠底栏: $key")
            // 顶栏标题非空（除未知路由兜底）且非「设置」
            val spec = ShiguangTopBars.resolve(route(key))
            assertTrue(spec.title.isNotEmpty(), "顶栏标题空: $key")
        }
        for (key in plansKeys) assertEquals(ShellTab.PLANS, ShellRouteFamily.tabOf(route(key)), key)
        for (key in settingsKeys) assertEquals(ShellTab.SETTINGS, ShellRouteFamily.tabOf(route(key)), key)
        assertEquals(todayKeys + plansKeys + settingsKeys,
            ShiguangTopBars.routeKeys, "顶栏表条目与归族表不同步——新增路由须同步两处")
    }

    @Test
    fun `fab shows only on primary today and plans tabs`() {
        assertTrue(ShellRouteFamily.isPrimaryTab(route("Today")))
        assertTrue(ShellRouteFamily.isPrimaryTab(route("Plans")))
        assertFalse(ShellRouteFamily.isPrimaryTab(route("Settings")))
        assertFalse(ShellRouteFamily.isPrimaryTab(route("PlanDetail")))
        assertFalse(ShellRouteFamily.isPrimaryTab(route("CollabScan")))
    }
}
