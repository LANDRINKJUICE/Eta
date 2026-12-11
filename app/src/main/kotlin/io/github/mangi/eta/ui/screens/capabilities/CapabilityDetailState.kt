package io.github.mangi.eta.ui.screens.capabilities

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.site.SiteArguments
import io.github.mangi.eta.agent.site.SiteCapabilityBinding
import io.github.mangi.eta.agent.site.SiteOperation
import io.github.mangi.eta.agent.site.SiteTester
import io.github.mangi.eta.agent.web.WebToolsProbe
import io.github.mangi.eta.data.model.WebToolBackend
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import java.util.Locale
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

internal class CapabilityDetailState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val capability: CapabilityKind,
) {
    var loaded by mutableStateOf(false)
        private set
    var failure by mutableStateOf<String?>(null)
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
    var result by mutableStateOf<CapabilityTestResult?>(null)
        private set

    /** 写盘必须串行：连点不同来源时，最后落盘的必须对应最后一次点击。 */
    private val writeLock = Mutex()
    private var snapshot: CapabilitySnapshot? = null

    private val capabilityName: String = when (capability) {
        CapabilityKind.Search -> "web_search"
        CapabilityKind.Read -> "fetch_url"
        CapabilityKind.Image -> "search_images"
    }

    init {
        refresh()
    }

    fun refresh() {
        scope.launch {
            try {
                apply(withContext(Dispatchers.IO) { loadCapabilitySnapshot(context) })
                failure = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failure = error.message ?: error.javaClass.simpleName
            } finally {
                loaded = true
            }
        }
    }

    private fun apply(next: CapabilitySnapshot) {
        snapshot = next
        sources = sourcesFor(next)
        selectedSource = initialSource(next)
        deepSeekConfigured = next.deepSeekConfigured
        customConfigured = when (capability) {
            CapabilityKind.Search -> next.customSearchConfigured
            CapabilityKind.Read -> next.customFetchConfigured
            CapabilityKind.Image -> next.customImageConfigured
        }
        sites = next.sites.filter { operationFor(it) != null }
        val boundSite = next.takenSite[capabilityName]
        selectedSiteId = boundSite ?: selectedSiteId?.takeIf { id -> sites.any { it.id == id } }
            ?: sites.firstOrNull()?.id
        warnings = next.duplicateWarnings + next.brokenWarnings
    }

    /** 站点在当前能力下用哪个操作接管：搜图优先图集卡片，搜索/读取优先非写操作。 */
    private fun operationFor(site: CapabilitySite): SiteOperation? = when (capability) {
        CapabilityKind.Image -> site.gallery ?: site.primary
        else -> site.primary ?: site.gallery
    }

    fun select(source: CapabilitySource) {
        result = null
        scope.launch {
            writeLock.withLock {
                try {
                    withContext(Dispatchers.IO) { persist(source) }
                    // 落盘后必须从磁盘重算，不能信任本地选中态。
                    apply(withContext(Dispatchers.IO) { loadCapabilitySnapshot(context) })
                    failure = null
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    failure = error.message ?: error.javaClass.simpleName
                    // 失败要把界面拉回磁盘真实值，否则显示"已选择"但实际没变。
                    runCatching { apply(withContext(Dispatchers.IO) { loadCapabilitySnapshot(context) }) }
                }
            }
        }
    }

    fun selectSite(siteId: String) {
        selectedSiteId = siteId
        result = null
        if (selectedSource == CapabilitySource.Sites) select(CapabilitySource.Sites)
    }

    private suspend fun persist(source: CapabilitySource) {
        if (source == CapabilitySource.Sites) {
            val site = sites.firstOrNull { it.id == selectedSiteId }
                ?: throw IllegalStateException("没有可接管的站点：先在站点页添加一个站点")
            val operation = operationFor(site)
                ?: throw IllegalStateException("站点「${site.name}」没有可用于接管的读取操作")
            SiteCapabilityBinding.bind(context, capabilityName, site.id, operation.name)
            return
        }
        // 先清掉站点接管，否则内置来源会被遮蔽。
        SiteCapabilityBinding.bind(context, capabilityName, null, null)
        val settings = WebToolsSettingsRepository.settings()
        val backend = when (source) {
            CapabilitySource.DeepSeek -> WebToolBackend.DEEPSEEK
            CapabilitySource.Custom -> WebToolBackend.CUSTOM
            else -> WebToolBackend.BUILTIN
        }
        if (backend == WebToolBackend.CUSTOM) {
            val configured = when (capability) {
                CapabilityKind.Search -> settings.customSearch.url.isNotBlank()
                CapabilityKind.Read -> settings.customFetch.url.isNotBlank()
                CapabilityKind.Image -> settings.customImage.url.isNotBlank()
            }
            if (!configured) throw IllegalStateException("自定义接口还没填地址：先在下面填好并保存")
        }
        WebToolsSettingsRepository.save(
            when (capability) {
                CapabilityKind.Search -> settings.copy(searchBackend = backend)
                CapabilityKind.Read -> settings.copy(fetchBackend = backend)
                CapabilityKind.Image -> settings.copy(imageBackend = backend)
            },
        )
    }

    fun test(probeKeyword: String) {
        if (testing) return
        testing = true
        result = null
        scope.launch {
            val started = SystemClock.elapsedRealtime()
            try {
                val response = withContext(Dispatchers.IO) {
                    val current = snapshot ?: loadCapabilitySnapshot(context)
                    val boundSite = current.takenSite[capabilityName]
                    val boundOperation = current.takenOperation[capabilityName]
                    if (selectedSource == CapabilitySource.Sites && boundSite != null && boundOperation != null) {
                        SiteTester.test(
                            context,
                            boundSite,
                            boundOperation,
                            JSONObject(),
                        )
                    } else {
                        // 探针必须按当前选中的后端跑：否则选 DeepSeek/自定义时测的是内置，
                        // 结果卡会骗人。
                        val useConfigured = selectedSource == CapabilitySource.DeepSeek ||
                            selectedSource == CapabilitySource.Custom
                        val config = if (useConfigured) {
                            WebToolsSettingsRepository.resolveRuntimeConfig(context)
                        } else {
                            io.github.mangi.eta.agent.web.WebToolsRuntimeConfig()
                        }
                        WebToolsProbe.probe(context, capabilityName, runtimeConfig = { config })
                    }
                }
                result = probeResult(response, SystemClock.elapsedRealtime() - started)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                result = CapabilityTestResult(
                    ok = false,
                    metrics = listOf(
                        CapabilityMetric(
                            R.string.capability_kv_elapsed,
                            formatElapsed(SystemClock.elapsedRealtime() - started),
                        ),
                    ),
                    preview = null,
                    hint = error.message ?: error.javaClass.simpleName,
                )
            } finally {
                testing = false
            }
        }
    }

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
        val count = response.optInt("count", -1).takeIf { it >= 0 }
        return CapabilityTestResult(
            ok = ok,
            metrics = buildList {
                code?.let { add(CapabilityMetric(R.string.capability_kv_code, it)) }
                status?.let { add(CapabilityMetric(R.string.capability_kv_http, it.toString())) }
                count?.let { add(CapabilityMetric(R.string.capability_kv_parsed, it.toString())) }
                add(CapabilityMetric(R.string.capability_kv_elapsed, formatElapsed(elapsedMs)))
            },
            preview = preview.takeIf { ok },
            hint = message.takeIf { !ok },
        )
    }
}

private fun formatElapsed(ms: Long): String =
    if (ms < 1_000) "${ms}ms" else String.format(Locale.US, "%.1fs", ms / 1_000.0)
