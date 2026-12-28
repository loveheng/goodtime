package app.shiguang.shiguang.ui.settings

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 设置编辑器内联校验对拍（B 档压平编辑层配套；behavior/settings_subpages.md §A/§B）：
 * 三校验按序优先级、边界（结束=开始判倒挂）、例外日单校验（相等合法）。
 */
class SettingsEditorSpecTest {

    @Test
    fun `一周节奏 名称空优先于星期空优先于时间倒挂`() {
        assertEquals("名称不能为空", SettingsEditorValidation.validateFixedSlot("  ", emptySet(), 540, 1080))
        assertEquals("至少选一个适用星期", SettingsEditorValidation.validateFixedSlot("上班", emptySet(), 1080, 540))
        assertEquals("结束须晚于开始", SettingsEditorValidation.validateFixedSlot("上班", setOf(1, 2), 540, 540))
        assertEquals("结束须晚于开始", SettingsEditorValidation.validateFixedSlot("上班", setOf(1, 2), 1080, 540))
    }

    @Test
    fun `一周节奏 合法条目通过`() {
        assertNull(SettingsEditorValidation.validateFixedSlot("上班", setOf(1, 2, 3, 4, 5), 540, 1080))
        assertNull(SettingsEditorValidation.validateFixedSlot(" 健身 ", setOf(6), 0, 60))
    }

    @Test
    fun `假期与出行 单校验 结束不早于开始`() {
        assertEquals(
            "结束日期须不早于开始",
            SettingsEditorValidation.validateExceptionWindow("2026-12-05", "2026-12-01"),
        )
        assertNull(SettingsEditorValidation.validateExceptionWindow("2026-12-01", "2026-12-01"))
        assertNull(SettingsEditorValidation.validateExceptionWindow("2026-12-01", "2026-12-05"))
    }
}
