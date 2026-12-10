package io.github.mangi.eta.agent.site

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 站点限速器：假时钟 + 假 sleeper，验证「超限等待」而不是「超限失败」。 */
class SiteRateLimiterTest {
    @Test
    fun `rpm zero means unlimited and never sleeps`() {
        val clock = AtomicLong(1_000L)
        val sleeps = mutableListOf<Long>()
        val limiter = SiteRateLimiter(clock = clock::get, sleeper = { sleeps += it })

        repeat(100) { assertEquals(0L, limiter.acquire("pixiv", 0)) }
        // 负数同样当不限速，别让调用方漏了 coerce 就卡死
        repeat(5) { assertEquals(0L, limiter.acquire("pixiv", -7)) }

        assertEquals(emptyList<Long>(), sleeps)
        // 不限速不记状态：计数和窗口都不该被写出来
        val snapshot = limiter.snapshot("pixiv", 0)
        assertEquals(0, snapshot.getInt("used"))
        assertEquals(0L, snapshot.getLong("window_remaining_ms"))
    }

    @Test
    fun `requests inside the window are granted without waiting`() {
        val now = 0L
        val sleeps = mutableListOf<Long>()
        val limiter = SiteRateLimiter(clock = { now }, sleeper = { sleeps += it })

        repeat(5) { assertEquals(0L, limiter.acquire("pixiv", 5)) }

        assertEquals(emptyList<Long>(), sleeps)
        assertEquals(5, limiter.snapshot("pixiv", 5).getInt("used"))
    }

    @Test
    fun `over quota waits exactly the rest of the window`() {
        var now = 1_000L
        val sleeps = mutableListOf<Long>()
        val limiter = SiteRateLimiter(
            clock = { now },
            sleeper = { ms ->
                sleeps += ms
                now += ms
            },
        )

        repeat(3) { assertEquals(0L, limiter.acquire("pixiv", 3)) }
        now += 12_000L
        // 窗口起点 1000，已过 12s：还要等 60s - 12s = 48s
        assertEquals(48_000L, limiter.acquire("pixiv", 3))

        assertEquals(listOf(48_000L), sleeps)
        // 醒来是新窗口的第一笔，计数是 1 而不是接着上一窗口的 4
        assertEquals(1, limiter.snapshot("pixiv", 3).getInt("used"))
    }

    @Test
    fun `expired window restarts counting`() {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val limiter = SiteRateLimiter(
            clock = { now },
            sleeper = { ms ->
                sleeps += ms
                now += ms
            },
        )

        repeat(2) { assertEquals(0L, limiter.acquire("pixiv", 2)) }
        now += 60_000L

        assertEquals(0L, limiter.acquire("pixiv", 2))
        assertEquals(emptyList<Long>(), sleeps)
        assertEquals(1, limiter.snapshot("pixiv", 2).getInt("used"))
    }

    @Test
    fun `sites do not share a quota`() {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val limiter = SiteRateLimiter(
            clock = { now },
            sleeper = { ms ->
                sleeps += ms
                now += ms
            },
        )

        repeat(2) { limiter.acquire("pixiv", 2) }
        // pixiv 打满不影响 bilibili，否则多站点并发会互相拖死
        repeat(2) { assertEquals(0L, limiter.acquire("bilibili", 2)) }

        assertEquals(emptyList<Long>(), sleeps)
        assertEquals(2, limiter.snapshot("pixiv", 2).getInt("used"))
        assertEquals(2, limiter.snapshot("bilibili", 2).getInt("used"))
    }

    @Test
    fun `reset clears one site and resetAll clears every site`() {
        var now = 0L
        val limiter = SiteRateLimiter(
            clock = { now },
            sleeper = { ms -> now += ms },
        )

        repeat(2) { limiter.acquire("pixiv", 2) }
        repeat(2) { limiter.acquire("bilibili", 2) }
        limiter.reset("pixiv")
        assertEquals(0, limiter.snapshot("pixiv", 2).getInt("used"))
        assertEquals(2, limiter.snapshot("bilibili", 2).getInt("used"))
        // 清掉之后同一窗口内立刻又能发满，说明配额是真的归零了
        repeat(2) { assertEquals(0L, limiter.acquire("pixiv", 2)) }

        limiter.resetAll()
        assertEquals(0, limiter.snapshot("bilibili", 2).getInt("used"))
    }

    @Test
    fun `snapshot reports site rpm used and remaining window`() {
        var now = 5_000L
        val limiter = SiteRateLimiter(clock = { now }, sleeper = { ms -> now += ms })

        repeat(2) { limiter.acquire("pixiv", 30) }
        now += 23_456L

        val snapshot = limiter.snapshot("pixiv", 30)
        assertEquals("pixiv", snapshot.getString("site"))
        assertEquals(30, snapshot.getInt("rpm"))
        assertEquals(2, snapshot.getInt("used"))
        assertEquals(36_544L, snapshot.getLong("window_remaining_ms"))
        // 字段齐全且不多不少：集成方按这份结构回给模型
        assertEquals(4, snapshot.length())
        // 负 rpm 对外只报 0（不限速），别把 -1 透出去
        assertEquals(0, limiter.snapshot("pixiv", -1).getInt("rpm"))
    }

    @Test
    fun `concurrent acquire neither overruns nor loses grants`() {
        val threads = 8
        val perThread = 10
        val rpm = 5
        val clock = AtomicLong(0L)
        val sleeps: MutableList<Long> = Collections.synchronizedList(mutableListOf<Long>())
        val waits: MutableList<Long> = Collections.synchronizedList(mutableListOf<Long>())
        val failures: MutableList<Throwable> = Collections.synchronizedList(mutableListOf<Throwable>())
        // 假 sleeper 直接推进共享假时钟：真 sleep 会让这条用例变慢又不稳定
        val limiter = SiteRateLimiter(
            clock = clock::get,
            sleeper = { ms ->
                sleeps += ms
                clock.addAndGet(ms)
            },
        )

        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        repeat(threads) {
            Thread {
                try {
                    start.await()
                    repeat(perThread) { waits += limiter.acquire("pixiv", rpm) }
                } catch (error: Throwable) {
                    failures += error
                } finally {
                    done.countDown()
                }
            }.start()
        }
        start.countDown()
        assertTrue(done.await(30, TimeUnit.SECONDS))

        assertEquals(emptyList<Throwable>(), failures)
        // 不能丢：每次 acquire 都必须返回（0 表示没等，正数表示等过）
        assertEquals(threads * perThread, waits.size)
        assertTrue(waits.all { it >= 0L })

        // 每次等待都只到窗口边界，所以单次等待不可能超过一个窗口
        assertTrue(sleeps.isNotEmpty())
        assertTrue(sleeps.all { it in 1L..60_000L })
        // 假时钟只被 sleeper 推进，两边必须对得上，否则等待时长算错了
        assertEquals(sleeps.sum(), clock.get())

        // 80 次请求、每窗口 5 次 = 必须用满 16 个窗口，也就是至少跨 15 个边界；
        // 每个边界只能靠一次 ≤60s 的等待跨过去，所以累计等待必然 ≥ 15 分钟
        assertTrue(clock.get() >= 15 * 60_000L)
        assertTrue(sleeps.size >= 15)

        // 不能超限：收尾时已用配额不会超过 rpm
        val used = limiter.snapshot("pixiv", rpm).getInt("used")
        assertTrue(used in 0..rpm)
    }
}
