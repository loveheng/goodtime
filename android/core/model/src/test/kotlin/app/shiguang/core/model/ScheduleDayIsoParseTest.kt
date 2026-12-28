package app.shiguang.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** ISO 日期解析单源钉（audit-hardening B2）：action 层四份 Boolean 拷贝收敛于此。 */
class ScheduleDayIsoParseTest {

    @Test
    fun `合法日历日解析成功`() {
        assertEquals(java.time.LocalDate.of(2027, 2, 28), ScheduleDay.tryParseIsoDate("2027-02-28"))
        assertEquals(java.time.LocalDate.of(2028, 2, 29), ScheduleDay.tryParseIsoDate("2028-02-29"))
    }

    @Test
    fun `格式非法拒`() {
        assertNull(ScheduleDay.tryParseIsoDate("2027-2-28"))
        assertNull(ScheduleDay.tryParseIsoDate("20270228"))
        assertNull(ScheduleDay.tryParseIsoDate("2027-02-28x"))
        assertNull(ScheduleDay.tryParseIsoDate(""))
    }

    @Test
    fun `日历不合法拒不回绕`() {
        assertNull(ScheduleDay.tryParseIsoDate("2027-02-30"))
        assertNull(ScheduleDay.tryParseIsoDate("2027-13-01"))
        assertNull(ScheduleDay.tryParseIsoDate("2027-00-10"))
        assertNull(ScheduleDay.tryParseIsoDate("2027-02-00"))
    }
}
