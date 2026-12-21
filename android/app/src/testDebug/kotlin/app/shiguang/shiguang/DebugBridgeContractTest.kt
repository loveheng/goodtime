package app.shiguang.shiguang

import com.appdebugbridge.DebugRouteRegistry
import com.appdebugbridge.actions.ActionContract
import com.appdebugbridge.ui.SemanticsNodeDescriptor
import com.appdebugbridge.ui.semanticsTreeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * app-debug-bridge 0.5.5 宿主接入契约（debug 变体 JVM 单测，零 adb / 零真机）。
 * 覆盖升级后宿主依赖的三处能力：内置动作契约、带参路由并存、勾选态语义投影；
 * 另守护采集器页名归一（像素基线/走查脚本 → 原生白名单路由）。
 */
class DebugBridgeContractTest {

    @Test
    fun `0_5_5 内置动作与定位器契约齐备`() {
        assertTrue(ActionContract.BUILTIN_IDS.contains("type_text"))
        assertTrue(ActionContract.BUILTIN_IDS.contains("ime_visible"))
        assertTrue(ActionContract.BUILTIN_IDS.contains("wait_ui"))
        assertTrue(ActionContract.LOCATORS.containsKey("checked"))
        assertTrue(ActionContract.LOCATORS.containsKey("editable"))
        assertTrue(ActionContract.KNOWN_GAPS.any { it["id"] == "system_screencap" })
    }

    @Test
    fun `带参路由与无参白名单并存且同名带参优先`() {
        var simpleInvocations = 0
        var receivedArgs: Map<String, Any?> = emptyMap()
        val registry = DebugRouteRegistry(
            builders = mapOf("today" to { simpleInvocations++ }, "detail" to { simpleInvocations++ }),
            paramBuilders = mapOf("detail" to { args -> receivedArgs = args }),
        )

        assertTrue(registry.contains("today"))
        assertTrue(registry.contains("detail"))
        assertEquals(setOf("today", "detail"), registry.pages.toSet())
        assertFalse(registry.contains("unknown"))

        registry.builderFor("today")?.invoke()
        assertEquals(1, simpleInvocations)
        registry.builderForWithArgs("detail")?.invoke(mapOf("bundle_id" to "b1"))
        assertEquals(mapOf("bundle_id" to "b1"), receivedArgs)
        assertNull(registry.builderForWithArgs("today"))
    }

    @Test
    fun `语义节点投影保留勾选态与可编辑锚点`() {
        val nodes = semanticsTreeProvider(
            listOf(
                SemanticsNodeDescriptor(
                    key = "switch",
                    checked = false,
                    toggleState = "off",
                    editable = true,
                ),
            ),
            "compose",
        )

        assertEquals(1, nodes.size)
        assertFalse(nodes[0].checked ?: true)
        assertEquals("off", nodes[0].toggleState)
        assertTrue(nodes[0].editable)

        val noToggle = semanticsTreeProvider(
            listOf(SemanticsNodeDescriptor(key = "plain")),
            "compose",
        )
        assertNull(noToggle[0].checked)
        assertNull(noToggle[0].toggleState)
    }

    @Test
    fun `采集器页名归一覆盖像素基线别名且未知页原样透传`() {
        assertEquals("collab_friends", DebugBridgeNavContract.resolvePage("friends"))
        assertEquals("collab_member_calendar", DebugBridgeNavContract.resolvePage("member_calendar"))
        assertEquals("collab_my_qr", DebugBridgeNavContract.resolvePage("my_qr"))
        assertEquals("collab_safety_number", DebugBridgeNavContract.resolvePage("safety_number"))
        assertEquals("collab_compose_bundle", DebugBridgeNavContract.resolvePage("compose_bundle"))
        assertEquals("collab_audit_timeline", DebugBridgeNavContract.resolvePage("audit_timeline"))
        assertEquals("collab_decision_matrix", DebugBridgeNavContract.resolvePage("decision_matrix"))
        assertEquals("collab_scan", DebugBridgeNavContract.resolvePage("scan"))
        assertEquals("collab_canvas", DebugBridgeNavContract.resolvePage("collab_canvas"))
        assertEquals("today", DebugBridgeNavContract.resolvePage("today"))
        assertNull(DebugBridgeNavContract.resolvePage(null))
    }
}
