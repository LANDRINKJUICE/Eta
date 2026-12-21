package io.github.mangi.eta.ui.screens.capabilities

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.site.SiteArguments
import io.github.mangi.eta.agent.site.SiteCapabilityBinding
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteOperation
import io.github.mangi.eta.agent.site.SiteTester
import io.github.mangi.eta.agent.web.WebToolsProbe
import io.github.mangi.eta.agent.web.WebToolsRuntimeConfig
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.model.WebToolBackend
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 二级页里可选的来源；每个能力只列自己支持的那几个。 */
internal enum class CapabilitySource { BuiltinBing, BuiltinRead, DeepSeek, Custom, Sites }

/** 列表行的种类：内置 / DeepSeek / 一份自定义接口 / 一个接管站点。 */
internal enum class CapabilityRowKind { Builtin, DeepSeek, Custom, Site }

/**
 * 列表页的一行。文案不在这里拼：名称与摘要按 [kind] 由界面取资源或取 host，
 * 状态层只给数据，否则中英文切换会在状态里留下旧语言字符串。
 */
internal data class CapabilityRowUi(
    val kind: CapabilityRowKind,
    val id: String,
    val name: String,
    val host: String,
    val selected: Boolean,
    val configured: Boolean,
    /** 只有 DeepSeek 与自定义接口有配置项，才给行尾箭头。 */
    val hasChevron: Boolean,
)

/** 状态层只给错误码与诊断值；文案在界面层按当前语言取（见 CapabilityFailure.text）。 */
internal enum class CapabilityError {
    /** 读磁盘失败。 */
    LoadFailed,

    /** 要把能力交给站点，但此刻没有选中的站点。 */
    SiteMissing,

    /** 选中的站点没有可用于接管的读取操作。 */
    SiteOperationMissing,

    /** 界面显示的是站点来源，磁盘上却没有站点接管这个能力。 */
    SiteNotBound,

    /** 下层抛出的其它失败，原样带诊断信息。 */
    Unexpected,
}

internal data class CapabilityFailure(
    val error: CapabilityError,
    /** 下层原样给出的诊断信息（工具 / 存储层自己的 message）；状态层自己判定的问题为空。 */
    val detail: String? = null,
    /** SiteOperationMissing 时是站点名。 */
    val siteName: String? = null,
)

/**
 * 一次测试连接的完整结论。
 *
 * CapabilityTestResult 只描述"这一次调用得到了什么"；测的是哪个来源、什么时候测的属于调用上下文。
 * 少了任何一项，结果卡都会把旧结论说成界面当前状态的结论。
 */
internal data class CapabilityTestOutcome(
    val result: CapabilityTestResult,
    val source: CapabilitySource,
    /** 站点来源时是「站点名 · 操作名」，其余来源为空。 */
    val siteLabel: String?,
    val testedAtEpochMs: Long,
    /** 状态层自己判定的失败：hint 文案要按当前语言取，这里只带错误码。 */
    val failure: CapabilityFailure? = null,
)

/** 状态层自己判定的失败；message 只给日志看，不直接给用户。 */
private class CapabilityException(
    val error: CapabilityError,
    val siteName: String? = null,
) : Exception(error.name)

/**
 * 读盘阶段定下"这次测谁、怎么测"。
 *
 * 真正发请求在写锁之外跑：来源切换不会被一次测试卡住，中途换了来源时结果按作废处理。
 */
private sealed interface CapabilityProbePlan {
    class Web(val config: WebToolsRuntimeConfig) : CapabilityProbePlan

    class Site(
        val siteId: String,
        val operationName: String,
        val operation: SiteOperation?,
        val label: String,
    ) : CapabilityProbePlan

    class Blocked(val failure: CapabilityFailure) : CapabilityProbePlan
}

private const val PROBE_URL = "https://example.com/"
private const val MAX_PADDED_PROBE_LENGTH = 1_024

internal class CapabilityDetailState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val capability: CapabilityKind,
) {
    var loaded by mutableStateOf(false)
        private set
    var failure by mutableStateOf<CapabilityFailure?>(null)
        private set
    var warnings by mutableStateOf<List<String>>(emptyList())
        private set
    var sources by mutableStateOf<List<CapabilitySource>>(emptyList())
        private set
    var selectedSource by mutableStateOf<CapabilitySource?>(null)
        private set
    var deepSeekConfigured by mutableStateOf(false)
        private set
    var customConfigured by mutableStateOf(false)
        private set
    var sites by mutableStateOf<List<CapabilitySite>>(emptyList())
        private set
    var selectedSiteId by mutableStateOf<String?>(null)
        private set
    var testing by mutableStateOf(false)
        private set
    var result by mutableStateOf<CapabilityTestOutcome?>(null)
        private set
    var rows by mutableStateOf<List<CapabilityRowUi>>(emptyList())
        private set

    /** 写盘必须串行：连点不同来源时，最后落盘的必须对应最后一次点击。 */
    private val writeLock = Mutex()

    /** 来源、站点或表单一变，旧结果就作废；测试跑完时对不上就丢弃。 */
    private var resultEpoch = 0

    // 只保留一份"能力→字符串"映射：两份写岔了，界面与数据层会各认各的。
    private val capabilityName: String = capability.dataCapabilityName

    /** fetch_url 的 count 是正文字符数，搜索 / 搜图是条目数；共用一个标签会让人把 500 字读成 500 条。 */
    private val countLabelRes: Int =
        if (capability == CapabilityKind.Read) R.string.capability_kv_chars else R.string.capability_kv_items

    init {
        // 每次进页面都新建 state；没有上次快照首帧空白、数据到后整页出现，就是「闪跳」。
        lastSnapshots[capability]?.let { cached ->
            apply(cached)
            loaded = true
        }
        refresh()
    }

    fun refresh() {
        scope.launch {
            // 与来源切换共用一把锁：重读不能插在"落盘"和"重算"之间，否则界面会退回旧值。
            writeLock.withLock {
                try {
                    val next = withContext(Dispatchers.IO) { loadCapabilitySnapshot(context) }
                    apply(next)
                    lastSnapshots[capability] = next
                    failure = null
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    failure = CapabilityFailure(CapabilityError.LoadFailed, detail = describe(error))
                } finally {
                    loaded = true
                }
            }
        }
    }

    private fun apply(next: CapabilitySnapshot) {
        sources = sourcesFor(next)
        selectedSource = initialSource(next)
        deepSeekConfigured = next.deepSeekConfigured
        customConfigured = when (capability) {
            CapabilityKind.Search -> next.customSearchConfigured
            CapabilityKind.Read -> next.customFetchConfigured
            CapabilityKind.Image -> next.customImageConfigured
        }
        sites = next.sites.filter { operationFor(it) != null }
        // 只认真正接管的站点：把列表第一项画成已选中，会让用户以为已经接管，其实来源还没切过去。
        selectedSiteId = next.takenSite[capabilityName]
        next.credentialsReadFailure?.let { detail ->
            // 读不到 ≠ 没配置：工具侧这时报的是未知，界面若只说「未配置」就是两层结论相反。
            AndroidAgentLogger.warnThrottled("capability_credentials_unreadable") {
                "凭据库读取失败，密钥状态未知：$detail"
            }
        }
        // cookie 库读失败时登录态不可信，把失败原因一并显示，别让用户以为站点真的掉了登录。
        warnings = next.duplicateWarnings + next.brokenWarnings + listOfNotNull(
            next.sessionReadFailure,
            // 密钥状态未知时单独说「凭据读取失败」，不能让它落成「未配置」。
            next.credentialsReadFailure?.let { context.getString(R.string.web_tools_credentials_lost) },
        )
        rows = buildRows(next)
    }

    /** 来源行：内置一项、DeepSeek 一项、每份已保存接口一项；站点由界面另起一组。 */
    private fun buildRows(next: CapabilitySnapshot): List<CapabilityRowUi> {
        val endpoints = next.endpointsByCapability[capabilityName].orEmpty()
        val activeId = next.activeEndpointByCapability[capabilityName].orEmpty()
        val current = selectedSource
        val result = mutableListOf<CapabilityRowUi>()
        result += CapabilityRowUi(
            kind = CapabilityRowKind.Builtin,
            id = "",
            name = "",
            host = "",
            selected = current == builtinSource(),
            configured = true,
            hasChevron = false,
        )
        if (capability != CapabilityKind.Image) {
            result += CapabilityRowUi(
                kind = CapabilityRowKind.DeepSeek,
                id = "",
                name = "",
                host = next.deepSeekBaseUrl,
                selected = current == CapabilitySource.DeepSeek,
                // 密钥库读不出来时"有没有密钥"是未知；标成未配置等于替用户下了一个没有依据的结论。
                configured = next.deepSeekConfigured || next.credentialsReadFailure != null,
                hasChevron = true,
            )
        }
        endpoints.forEach { endpoint ->
            result += CapabilityRowUi(
                kind = CapabilityRowKind.Custom,
                id = endpoint.id,
                name = WebToolsSettingsRepository.endpointName(endpoint),
                host = WebToolsSettingsRepository.endpointHost(endpoint),
                selected = current == CapabilitySource.Custom && endpoint.id == activeId,
                configured = endpoint.url.isNotBlank(),
                hasChevron = true,
            )
        }
        return result
    }

    private fun builtinSource(): CapabilitySource =
        if (capability == CapabilityKind.Read) CapabilitySource.BuiltinRead else CapabilitySource.BuiltinBing

    /** 站点在当前能力下用哪个操作接管：搜图优先图集卡片，搜索/读取优先非写操作。 */
    private fun operationFor(site: CapabilitySite): SiteOperation? = when (capability) {
        CapabilityKind.Image -> site.gallery ?: site.primary
        else -> site.primary ?: site.gallery
    }

    /**
     * [siteId] 只在来源是站点时用：点下去的那一刻就定下来，
     * 之后界面状态被重读覆盖也不会绑错站点。
     */
    fun select(source: CapabilitySource, siteId: String? = null) {
        clearResult()
        scope.launch {
            writeLock.withLock {
                try {
                    withContext(Dispatchers.IO) { persist(source, siteId) }
                    // 落盘后必须从磁盘重算，不能信任本地选中态。
                    apply(withContext(Dispatchers.IO) { loadCapabilitySnapshot(context) })
                    failure = null
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    failure = error.toFailure()
                    // 失败要把界面拉回磁盘真实值，否则显示"已选择"但实际没变。
                    runCatching { apply(withContext(Dispatchers.IO) { loadCapabilitySnapshot(context) }) }
                }
            }
        }
    }

    fun selectSite(siteId: String) {
        selectedSiteId = siteId
        select(CapabilitySource.Sites, siteId)
    }

    /** 列表行 → 对应来源。选一份已保存接口时同时把生效指针指过去。 */
    fun selectRow(row: CapabilityRowUi) {
        when (row.kind) {
            CapabilityRowKind.Builtin -> select(builtinSource())
            CapabilityRowKind.DeepSeek -> select(CapabilitySource.DeepSeek)
            CapabilityRowKind.Custom -> selectEndpoint(row.id)
            CapabilityRowKind.Site -> selectSite(row.id)
        }
    }

    private fun selectEndpoint(endpointId: String) {
        clearResult()
        scope.launch {
            writeLock.withLock {
                try {
                    withContext(Dispatchers.IO) { persistEndpoint(endpointId) }
                    apply(withContext(Dispatchers.IO) { loadCapabilitySnapshot(context) })
                    failure = null
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    failure = error.toFailure()
                    runCatching { apply(withContext(Dispatchers.IO) { loadCapabilitySnapshot(context) }) }
                }
            }
        }
    }

    /** 切接口与切后端必须一次落盘：分两次写，中间失败就会出现"接口换了、后端还是内置"。 */
    private suspend fun persistEndpoint(endpointId: String) {
        WebToolsSettingsRepository.updateSettings { settings ->
            val next = WebToolsSettingsRepository.selectEndpoint(settings, capabilityName, endpointId)
            when (capability) {
                CapabilityKind.Search -> next.copy(searchBackend = WebToolBackend.CUSTOM)
                CapabilityKind.Read -> next.copy(fetchBackend = WebToolBackend.CUSTOM)
                CapabilityKind.Image -> next.copy(imageBackend = WebToolBackend.CUSTOM)
            }
        }
        SiteCapabilityBinding.bind(context, capabilityName, null, null)
    }

    /** 来源、站点或表单变化时调用：旧结果描述的是旧配置，留着就会替新配置背书。 */
    fun clearResult() {
        result = null
        resultEpoch++
    }

    private suspend fun persist(source: CapabilitySource, siteId: String?) {
        if (source == CapabilitySource.Sites) {
            val site = sites.firstOrNull { it.id == (siteId ?: selectedSiteId) }
                ?: throw CapabilityException(CapabilityError.SiteMissing)
            val operation = operationFor(site)
                ?: throw CapabilityException(CapabilityError.SiteOperationMissing, site.name)
            SiteCapabilityBinding.bind(context, capabilityName, site.id, operation.name)
            return
        }
        val backend = when (source) {
            CapabilitySource.DeepSeek -> WebToolBackend.DEEPSEEK
            CapabilitySource.Custom -> WebToolBackend.CUSTOM
            else -> WebToolBackend.BUILTIN
        }

        // 切来源只是改指针：缺密钥/缺地址由运行时报明确错误，列表用"未配置"标签提醒。
        // 之前在这里拦，结果点了不切换，看着像按钮坏了。
        // 先清掉站点接管，否则内置来源会被遮蔽。
        SiteCapabilityBinding.bind(context, capabilityName, null, null)
        // 只改后端字段并走事务：整表 save 会用这份旧快照盖掉模型工具刚写进来的接口。
        WebToolsSettingsRepository.updateSettings { disk ->
            when (capability) {
                CapabilityKind.Search -> disk.copy(searchBackend = backend)
                CapabilityKind.Read -> disk.copy(fetchBackend = backend)
                CapabilityKind.Image -> disk.copy(imageBackend = backend)
            }
        }
    }

    /**
     * [source] 是界面此刻显示的来源（pendingSource 优先），不是磁盘上的来源：
     * 落盘失败时磁盘还是旧值，跟着磁盘走就成了"点 A 测 B"。
     */
    fun test(probeKeyword: String, source: CapabilitySource) {
        if (testing) return
        testing = true
        clearResult()
        val epoch = resultEpoch
        scope.launch {
            val started = SystemClock.elapsedRealtime()
            try {
                publish(epoch, runTest(source, probeKeyword, started))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                publish(epoch, failedOutcome(source, describe(error), SystemClock.elapsedRealtime() - started))
            } finally {
                testing = false
            }
        }
    }

    private suspend fun runTest(
        source: CapabilitySource,
        probeKeyword: String,
        started: Long,
    ): CapabilityTestOutcome {
        // 等正在落盘的来源切换结束再读磁盘，否则测到的是用户点下去之前的配置。
        val plan = withContext(Dispatchers.IO) { writeLock.withLock { planProbe(source) } }
        if (plan is CapabilityProbePlan.Blocked) return blockedOutcome(plan.failure, source)
        val response = withContext(Dispatchers.IO) { runProbe(plan, probeKeyword) }
        return CapabilityTestOutcome(
            result = probeResult(response, SystemClock.elapsedRealtime() - started),
            source = source,
            siteLabel = (plan as? CapabilityProbePlan.Site)?.label,
            testedAtEpochMs = System.currentTimeMillis(),
        )
    }

    private suspend fun planProbe(source: CapabilitySource): CapabilityProbePlan {
        if (source == CapabilitySource.Sites) {
            val current = loadCapabilitySnapshot(context)
            val boundSite = current.takenSite[capabilityName]
            val boundOperation = current.takenOperation[capabilityName]
            if (boundSite.isNullOrBlank() || boundOperation.isNullOrBlank()) {
                // 界面选的是站点、磁盘上却没绑定：回退内置会把内置的成功算到站点头上，直接判失败。
                return CapabilityProbePlan.Blocked(CapabilityFailure(CapabilityError.SiteNotBound))
            }
            val operation = SiteCatalog.all(context).firstOrNull { it.id == boundSite }
                ?.operations?.firstOrNull { it.name == boundOperation }
            return CapabilityProbePlan.Site(
                siteId = boundSite,
                operationName = boundOperation,
                operation = operation,
                label = current.taken[capabilityName] ?: "$boundSite · $boundOperation",
            )
        }
        val config = when (source) {
            CapabilitySource.DeepSeek, CapabilitySource.Custom -> {
                val backend = if (source == CapabilitySource.DeepSeek) {
                    WebToolBackend.DEEPSEEK
                } else {
                    WebToolBackend.CUSTOM
                }
                // 探针必须按界面选中的后端跑：否则选 DeepSeek/自定义时测的是内置，结果卡会骗人。
                WebToolsSettingsRepository.resolveRuntimeConfig(context).withBackend(backend)
            }
            else -> WebToolsRuntimeConfig()
        }
        return CapabilityProbePlan.Web(config)
    }

    private fun WebToolsRuntimeConfig.withBackend(backend: WebToolBackend): WebToolsRuntimeConfig =
        when (capability) {
            CapabilityKind.Search -> copy(searchBackend = backend)
            CapabilityKind.Read -> copy(fetchBackend = backend)
            CapabilityKind.Image -> copy(imageBackend = backend)
        }

    private fun runProbe(plan: CapabilityProbePlan, probeKeyword: String): JSONObject = when (plan) {
        is CapabilityProbePlan.Web ->
            WebToolsProbe.probe(context, capabilityName, runtimeConfig = { plan.config })
        is CapabilityProbePlan.Site -> {
            val operation = plan.operation
            if (operation == null) {
                // 目录里找不到这对「站点 / 操作」：让 SiteTester 自己回结构化失败，不在这里另造一套文案。
                SiteTester.test(context, plan.siteId, plan.operationName)
            } else {
                SiteTester.test(context, plan.siteId, plan.operationName, minimalSiteArguments(operation, probeKeyword))
            }
        }
        is CapabilityProbePlan.Blocked ->
            throw IllegalStateException("blocked probe must not run: ${plan.failure.error}")
    }

    private fun publish(epoch: Int, outcome: CapabilityTestOutcome) {
        if (epoch == resultEpoch) {
            result = outcome
            return
        }
        // 测的是点击那一刻的配置；中途换了来源或改了表单，这张卡已经不对应界面上的任何东西。
        AndroidAgentLogger.warnThrottled("capability_test_result_discarded") {
            "测试结果已丢弃：$capabilityName / ${outcome.source}，期间来源或表单变了"
        }
    }

    private fun blockedOutcome(failure: CapabilityFailure, source: CapabilitySource) = CapabilityTestOutcome(
        result = CapabilityTestResult(
            ok = false,
            metrics = listOf(CapabilityMetric(R.string.capability_kv_code, failure.error.name)),
            preview = null,
            hint = null,
        ),
        source = source,
        siteLabel = null,
        testedAtEpochMs = System.currentTimeMillis(),
        failure = failure,
    )

    private fun failedOutcome(source: CapabilitySource, detail: String, elapsedMs: Long) = CapabilityTestOutcome(
        result = CapabilityTestResult(
            ok = false,
            metrics = listOf(
                CapabilityMetric(R.string.capability_kv_elapsed, formatElapsed(elapsedMs)),
            ),
            preview = null,
            hint = detail,
        ),
        source = source,
        siteLabel = null,
        testedAtEpochMs = System.currentTimeMillis(),
    )

    private fun sourcesFor(snapshot: CapabilitySnapshot): List<CapabilitySource> = when (capability) {
        CapabilityKind.Search -> listOf(
            CapabilitySource.BuiltinBing,
            CapabilitySource.DeepSeek,
            CapabilitySource.Custom,
            CapabilitySource.Sites,
        )
        // 读取页以前没有「站点」来源，导致接管后无法在界面上显示或解除。
        CapabilityKind.Read -> listOf(
            CapabilitySource.BuiltinRead,
            CapabilitySource.DeepSeek,
            CapabilitySource.Custom,
            CapabilitySource.Sites,
        )
        CapabilityKind.Image -> listOf(
            CapabilitySource.BuiltinBing,
            CapabilitySource.Custom,
            CapabilitySource.Sites,
        )
    }

    /** 站点接管优先：以前只看后端，站点接管时界面仍显示内置，用户以为没生效。 */
    private fun initialSource(snapshot: CapabilitySnapshot): CapabilitySource {
        if (capabilityName in snapshot.taken) return CapabilitySource.Sites
        return when (capability) {
            CapabilityKind.Search -> snapshot.searchBackend.toSource(CapabilitySource.BuiltinBing)
            CapabilityKind.Read -> snapshot.fetchBackend.toSource(CapabilitySource.BuiltinRead)
            CapabilityKind.Image -> snapshot.imageBackend.toSource(CapabilitySource.BuiltinBing)
        }
    }

    private fun WebToolBackend.toSource(builtin: CapabilitySource): CapabilitySource = when (this) {
        WebToolBackend.BUILTIN -> builtin
        WebToolBackend.DEEPSEEK -> CapabilitySource.DeepSeek
        WebToolBackend.CUSTOM -> CapabilitySource.Custom
    }

    private fun probeResult(response: JSONObject, elapsedMs: Long): CapabilityTestResult {
        val ok = response.optBoolean("ok", false)
        val status = response.optInt("http_status", 0).takeIf { it > 0 }
        val code = response.optString("code").takeIf { it.isNotBlank() }
        val preview = response.optString("preview").takeIf { it.isNotBlank() }
        val message = response.optString("message").takeIf { it.isNotBlank() }
        // 站点执行器在"成功但一条没取到"时会写 output_note；不显示出来就是一张"成功但没东西"的卡。
        val note = response.optString("output_note").takeIf { it.isNotBlank() }
        val count = response.optInt("count", -1).takeIf { it >= 0 }
        return CapabilityTestResult(
            ok = ok,
            metrics = buildList {
                code?.let { add(CapabilityMetric(R.string.capability_kv_code, it)) }
                status?.let { add(CapabilityMetric(R.string.capability_kv_http, it.toString())) }
                count?.let { add(CapabilityMetric(countLabelRes, it.toString())) }
                add(CapabilityMetric(R.string.capability_kv_elapsed, formatElapsed(elapsedMs)))
            },
            preview = preview.takeIf { ok },
            hint = if (ok) note else message,
        )
    }

    private fun Throwable.toFailure(): CapabilityFailure = when (this) {
        is CapabilityException -> CapabilityFailure(error = error, siteName = siteName)
        else -> CapabilityFailure(error = CapabilityError.Unexpected, detail = describe(this))
    }

    companion object {
        /** 按能力分：三种能力的来源、站点与「已配置」各自独立，不能互相借。 */
        private val lastSnapshots = ConcurrentHashMap<CapabilityKind, CapabilitySnapshot>()
    }
}

/**
 * 下层错误的诊断串。
 *
 * 只回 message：Release 混淆后 javaClass.simpleName 会变成 v57 这类名字，念给用户等于没说；
 * 类名只进日志，那里能查，界面上只会变成噪音。
 */
private fun describe(error: Throwable): String {
    val message = error.message?.takeIf { it.isNotBlank() }
    if (message == null) {
        AndroidAgentLogger.warn("capability_failure_without_message: ${error.javaClass.name}")
    }
    val code = (error as? SiteCapabilityBinding.BindingException)?.code
    // code 是稳定的可查标识，有它就先给 code，再补能读的那一句。
    return when {
        code == null -> message.orEmpty()
        message == null -> code
        else -> "$code: $message"
    }
}

/**
 * 试跑站点操作时的最小实参：只补"必填、且定义里没有默认值"的参数。
 *
 * 定义里的 default 由执行器自己填；以前固定传空对象，必填参数直接被 SiteArguments.validate 拦下，
 * 站点来源的「测试连接」于是永远失败。
 */
private fun minimalSiteArguments(operation: SiteOperation, probeKeyword: String): JSONObject {
    val properties = runCatching {
        JSONObject(operation.parametersJson).optJSONObject("properties")
    }.getOrNull() ?: JSONObject()
    val defaults = SiteArguments.defaults(operation)
    val args = JSONObject()
    SiteArguments.required(operation).forEach { name ->
        if (name in defaults) return@forEach
        val value = minimalArgumentValue(name, properties.optJSONObject(name), probeKeyword)
        // 合成不出值的类型（数组 / 对象 / 没声明类型）留空：执行器会报"缺少必填参数"，比瞎猜一个值更准。
        if (value != null) args.put(name, value)
    }
    return args
}

private fun minimalArgumentValue(name: String, property: JSONObject?, probeKeyword: String): Any? {
    if (property == null) return null
    property.optJSONArray("enum")?.let { allowed ->
        return (0 until allowed.length()).firstNotNullOfOrNull { index ->
            allowed.opt(index)?.takeIf { it != JSONObject.NULL }
        }
    }
    return when (property.optString("type")) {
        "string" -> {
            val base = if (name.contains("url", ignoreCase = true) || property.optString("format") == "uri") {
                PROBE_URL
            } else {
                probeKeyword
            }
            val minLength = property.optInt("minLength", 0)
            val maxLength = property.optInt("maxLength", 0)
            // 探测词比 schema 要求的短：补足到 minLength，否则测试只会得到一句"长度不够"。
            val padded = if (minLength in (base.length + 1)..MAX_PADDED_PROBE_LENGTH) {
                base.repeat(minLength / base.length + 1).take(minLength)
            } else {
                base
            }
            if (maxLength in 1 until padded.length) padded.take(maxLength) else padded
        }
        "integer" -> {
            val minimum = property.optInt("minimum", 1)
            val maximum = property.optInt("maximum", Int.MAX_VALUE)
            minimum.takeIf { it <= maximum }
        }
        "number" -> {
            val minimum = property.optDouble("minimum", 1.0)
            val maximum = property.optDouble("maximum", Double.MAX_VALUE)
            minimum.takeIf { it <= maximum }
        }
        "boolean" -> false
        else -> null
    }
}

private fun formatElapsed(ms: Long): String =
    if (ms < 1_000) "${ms}ms" else String.format(Locale.US, "%.1fs", ms / 1_000.0)
