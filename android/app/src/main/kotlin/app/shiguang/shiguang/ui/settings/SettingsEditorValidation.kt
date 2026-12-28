package app.shiguang.shiguang.ui.settings

/**
 * 设置编辑器内联校验（纯 JVM 可测；behavior/settings_subpages.md §A/§B）：
 * rhythm 三校验按序返回首个错误文案、exceptions 单校验——与 sheet 内联提示
 * 逐字对齐，校验失败时 sheet 不关（原地提示）。
 */
internal object SettingsEditorValidation {
    fun validateFixedSlot(name: String, weekdays: Set<Int>, startMin: Int, endMin: Int): String? = when {
        name.trim().isEmpty() -> "名称不能为空"
        weekdays.isEmpty() -> "至少选一个适用星期"
        endMin <= startMin -> "结束须晚于开始"
        else -> null
    }

    /** yyyy-MM-dd 定长 ISO 串字典序即时间序，与 ScheduleDay.isoDate 口径一致。 */
    fun validateExceptionWindow(startIso: String, endIso: String): String? =
        if (endIso < startIso) "结束日期须不早于开始" else null
}
