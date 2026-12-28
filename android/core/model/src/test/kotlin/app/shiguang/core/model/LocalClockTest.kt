package app.shiguang.core.model

import kotlinx.coroutines.test.runTest
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 进程级取时访问位钉（audit-hardening B3）：缺省系统钟 + 宿主覆写生效。 */
class LocalClockTest {

    @Test
    fun `缺省为系统钟近似`() {
        val before = LocalDateTime.now().minusSeconds(5)
        val now = LocalClock.now()
        val after = LocalDateTime.now().plusSeconds(5)
        assertTrue(!now.isBefore(before) && !now.isAfter(after), "缺省实现应直取系统钟: $now")
    }

    @Test
    fun `覆写 provider 后取时跟随`() = runTest {
        val fake = LocalDateTime.of(2099, 1, 1, 7, 0)
        val old = LocalClock.provider
        try {
            LocalClock.provider = object : TimeProvider {
                override fun now(): LocalDateTime = fake
                override val ticks: kotlinx.coroutines.flow.SharedFlow<TimeSignal> =
                    kotlinx.coroutines.flow.MutableSharedFlow()
            }
            assertEquals(fake, LocalClock.now())
        } finally {
            LocalClock.provider = old
        }
    }
}
