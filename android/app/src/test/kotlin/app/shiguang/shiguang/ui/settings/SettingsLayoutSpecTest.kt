package app.shiguang.shiguang.ui.settings

import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 设置页「去卡中卡」布局不变量（纯 JVM 静态钉，撤修复即红）：
 * M3 Card 默认 surfaceContainerHighest、ListItem 默认 surface，深色下差两档会渲染出
 * 嵌在卡片里的深色行底块。故卡内所有行必须走 [FlatListItem]（containerColor=Transparent），
 * 严禁裸 ListItem 直接进卡。
 */
class SettingsLayoutSpecTest {
    /** Gradle 单测 cwd 可能是 android 或 android/app，向上找含 android/ 的仓库根。 */
    private fun locate(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "android/app/src/main").isDirectory) return dir
            dir = dir.parentFile
        }
        error("未定位到仓库根（cwd=${System.getProperty("user.dir")}）")
    }

    private val src = File(locate(), "android/app/src/main/kotlin/app/shiguang/shiguang/ui/settings/SettingsPage.kt").readText()

    @Test
    fun `卡内行统一透明底 无裸 ListItem 进卡`() {
        assertTrue(
            src.contains("containerColor = Color.Transparent"),
            "FlatListItem 必须把行容器色拍平为透明，否则深色下出现卡中卡",
        )
        // 仅允许 FlatListItem 封装内部那一处 ListItem( 调用，其余全走 FlatListItem
        val bareListItem = Regex("(?<!Flat)ListItem\\(").findAll(src).count()
        assertEquals(1, bareListItem, "SettingsPage 内只允许 FlatListItem 封装内部调用一次 ListItem")
    }

    @Test
    fun `所有卡内行组件均走 FlatListItem`() {
        assertTrue(src.contains("private fun FlatListItem("), "须有统一的行封装")
        assertTrue(src.contains("colors = ListItemDefaults.colors"), "FlatListItem 须显式覆写 ListItem colors")
    }
}
