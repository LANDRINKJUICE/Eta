package io.github.mangi.eta.agent.site

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.json.JSONObject

/**
 * 站点级发送限速：声明「每分钟最多 rpm 次」，配额打满时等到窗口结束再发，而不是让请求失败。
 *
 * 选固定窗口而不是滑动窗口：
 * - 每个站点只留两个字段（窗口起点、已用次数），[snapshot] 的 `window_remaining_ms` 正好是
 *   「离本窗口结束还有多久」，就是集成方要回给模型的口径；
 * - 等待时长一次算准，不用为每条请求存时间戳；也不会饿死——每次等待都严格朝窗口结束推进，
 *   醒来要么拿到配额，要么再等一个完整窗口。
 *
 * 已知代价：窗口边界会出现两倍突发（第 59 秒打满 N 次、第 61 秒再打满 N 次）。站点按秒级
 * 风控时这还不够平滑，那种场景要的是按 N/60s 匀速发牌的令牌桶，不在这一层做。
 *
 * 只用 kotlin 标准库 + org.json，不碰 Android API，单测才能直接在 JVM 跑。
 *
 * @param clock 取当前毫秒时间。测试注入假时钟。
 * @param sleeper 等待实现。测试注入「推进假时钟」的实现；默认 Thread.sleep 会真的阻塞调用
 *   线程，所以 [acquire] 只能在站点引擎的后台线程上调，不能是主线程。
 */
internal class SiteRateLimiter(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
) {
    /** 一个站点的窗口状态。字段只在 lock 里读写，所以不需要 volatile。 */
    private class Window(var start: Long) {
        var used = 0
    }

    private val lock = ReentrantLock()
    private val windows = HashMap<String, Window>()

    /**
     * 取一个发送许可，必要时阻塞到有配额为止。
     *
     * @return 本次实际等待的毫秒数；没等就是 0。多次等待会累加。
     */
    fun acquire(siteId: String, rpm: Int): Long {
        // 不限速就不落状态：站点先声明 rpm 再改成 0 时，不会留下没人清理的窗口。
        if (rpm <= 0) return 0L
        var waited = 0L
        while (true) {
            val sleepMs = lock.withLock { reserve(siteId, rpm) }
            if (sleepMs <= 0L) return waited
            // sleep 必须在锁外：锁是全局的，持锁 sleep 会把所有站点一起堵死。
            // 醒来必须重新排队，不能默认「睡到窗口结束就一定有我的配额」——同一时刻醒来的
            // 线程可能比剩余配额多，各自开新窗口会把计数算漏，等于放开突发。
            sleeper(sleepMs)
            waited += sleepMs
        }
    }

    /**
     * 该站点当前用掉的配额与窗口剩余时间，供集成方回给模型「这个站点被限速过、还剩多少」。
     *
     * rpm 传 0 或负数表示调用方此刻不限速：此时没有任何配额在生效，used 与
     * window_remaining_ms 一律报 0，不拿旧窗口的残留计数误导调用方。
     */
    fun snapshot(siteId: String, rpm: Int): JSONObject = lock.withLock {
        val window = windows[siteId]
        val elapsed = if (window == null) 0L else clock() - window.start
        // 窗口已过期（或时钟被回拨）等于「全新开始」，不能把上一窗口的计数报出去。
        val fresh = rpm <= 0 || window == null || elapsed >= WINDOW_MS || elapsed < 0L
        JSONObject()
            .put("site", siteId)
            // 负数和 0 都是不限速，对外统一报 0，免得集成方把 -1 当成别的含义。
            .put("rpm", rpm.coerceAtLeast(0))
            .put("used", if (fresh) 0 else (window?.used ?: 0))
            .put("window_remaining_ms", if (fresh) 0L else (WINDOW_MS - elapsed).coerceAtLeast(0L))
    }

    /** 站点被删或定义被重载时调用：旧配额属于旧定义，留着会让新定义一上来就限速。 */
    fun reset(siteId: String) {
        lock.withLock { windows.remove(siteId) }
    }

    fun resetAll() {
        lock.withLock { windows.clear() }
    }

    /** 有配额就扣一次并返回 0；没有就返回到窗口结束的毫秒数（保证 > 0）。 */
    private fun reserve(siteId: String, rpm: Int): Long {
        val now = clock()
        val window = windows.getOrPut(siteId) { Window(now) }
        val elapsed = now - window.start
        // 时钟被回拨（NTP 校准、用户改系统时间）时 elapsed 会是负数：继续用旧窗口会算出
        // 负数剩余时间，直接重开窗口更安全。
        if (elapsed >= WINDOW_MS || elapsed < 0L) {
            window.start = now
            window.used = 0
        }
        if (window.used < rpm) {
            window.used += 1
            return 0L
        }
        // 至少 1ms：让 sleeper 一定收到正数，也避免 0 时长在原地空转。
        return (window.start + WINDOW_MS - now).coerceAtLeast(1L)
    }

    private companion object {
        /** 站点限流口径都是「每分钟」，写死一个常量，snapshot 与 reserve 才是同一套算法。 */
        const val WINDOW_MS = 60_000L
    }
}
