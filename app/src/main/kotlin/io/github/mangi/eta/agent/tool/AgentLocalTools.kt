package io.github.mangi.eta.agent.tool

import android.content.Context
import android.view.Display
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.agent.browser.AgentBrowserSession
import io.github.mangi.eta.agent.context.PersonalSearchTools
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.DeviceControlUnavailableException
import io.github.mangi.eta.agent.device.LocalNetworkPermission
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.device.RootShellDeviceController
import io.github.mangi.eta.agent.media.ModelImageBudget
import io.github.mangi.eta.agent.model.AgentScreenObservationContract
import io.github.mangi.eta.agent.model.AgentSensitiveToolPolicy
import io.github.mangi.eta.agent.model.catalog.AgentFileToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentPhoneToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentTerminalToolCatalog
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentAppContext
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.GuiControlCoordinator
import io.github.mangi.eta.agent.skill.PublicGitHubSkillSource
import io.github.mangi.eta.agent.skill.SkillIndexService
import io.github.mangi.eta.agent.skill.SkillLoader
import io.github.mangi.eta.agent.skill.SkillPackageInstaller
import io.github.mangi.eta.agent.skill.SkillResourceReader
import io.github.mangi.eta.agent.terminal.DetachedTaskSupervisor
import io.github.mangi.eta.agent.terminal.EtaLayout
import io.github.mangi.eta.agent.terminal.RootShellTerminalController
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.agent.terminal.linux.SharedFolderMounts
import io.github.mangi.eta.agent.terminal.terminalEnvironment
import io.github.mangi.eta.agent.tool.chat.AgentImageTools
import io.github.mangi.eta.agent.tool.device.ActiveDisplayUnavailableException
import io.github.mangi.eta.agent.tool.device.AgentStructuredDeviceTools
import io.github.mangi.eta.agent.tool.device.AppLaunchTools
import io.github.mangi.eta.agent.tool.device.DeviceContextTool
import io.github.mangi.eta.agent.tool.device.GuiInteractionTools
import io.github.mangi.eta.agent.tool.device.InvalidToolArgumentException
import io.github.mangi.eta.agent.site.SiteArguments
import io.github.mangi.eta.agent.site.SiteCookieExport
import io.github.mangi.eta.agent.site.SiteCardEnvelope
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteOperationRunner
import io.github.mangi.eta.agent.site.toolName
import io.github.mangi.eta.agent.site.SiteTools
import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.agent.site.SiteTester
import io.github.mangi.eta.agent.web.AgentWebTools
import io.github.mangi.eta.agent.web.ImageSearchTools
import io.github.mangi.eta.agent.web.WebHttpTransport
import io.github.mangi.eta.agent.web.WebToolsConfigTools
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.core.AgentLogger
import io.github.mangi.eta.data.repository.AgentMemoryException
import io.github.mangi.eta.data.repository.AgentMemoryMutation
import io.github.mangi.eta.data.repository.AgentMemoryRepository
import io.github.mangi.eta.data.repository.AgentMemoryWriteResult
import io.github.mangi.eta.data.repository.LinuxEnvironmentSettingsRepository
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal class AgentLocalTools(
    private val context: Context,
    private val logger: AgentLogger,
    private val browserRunId: String = "",
    private val browserToolsEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_BROWSER_TOOLS)
    },
    private val terminalToolsEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_TERMINAL_TOOLS)
    },
    private val deviceDirectToolsEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_DIRECT_TOOLS)
    },
    private val deviceSensitiveReadToolsEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_READ_TOOLS)
    },
    private val deviceSensitiveActionToolsEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_ACTION_TOOLS)
    },
    private val memoryToolsEnabled: () -> Boolean = {
        runBlocking { AgentMemoryRepository.isEnabled() }
    },
    private val memoryWritable: Boolean = true,
    private val screenshotExcludedPackages: () -> Set<String> = { emptySet() },
    private val screenObservationProvider: (
        (AgentScreenObservationContract.Options) -> RootShellDeviceController.Observation
    )? = null,
    private val beforeToolExecution: (String) -> ToolExecutionDecision = {
        ToolExecutionDecision.Allow
    },
    skillIndexService: SkillIndexService? = null,
    skillLoader: SkillLoader? = null,
    skillResourceReader: SkillResourceReader? = null,
    githubSkillSource: PublicGitHubSkillSource? = null,
    skillPackageInstaller: SkillPackageInstaller? = null,
    runAvailableSkillIds: Set<String> = emptySet(),
    pendingSkillConflict: PendingSkillConflictCapability? = null,
    private val rootAvailable: () -> Boolean = { RootAccess.isGranted },
    private val virtualDisplayEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_VIRTUAL_DISPLAY_ENABLED)
    },
    private val isToolEnabled: (String) -> Boolean = {
        Prefs.isToolEnabled(it)
    },
    private val lsposedAvailable: () -> Boolean = { EtaApp.serviceInstance != null },
    private val guiControl: GuiControlCoordinator.RunControl? = null,
    private val imageBudgetProvider: () -> ModelImageBudget = { ModelImageBudget.DEFAULT },
    browserSession: AgentBrowserSession? = null,
) : AgentModelClient.ToolExecutor, AutoCloseable {

    private val closed = AtomicBoolean(false)

    @Volatile
    private var activeDisplayId: Int = Display.DEFAULT_DISPLAY

    private val browserSessionRef = lazy { browserSession ?: AgentBrowserSession() }
    private val deviceController = RootShellDeviceController(logger, screenshotExcludedPackages, rootAvailable)
    private val rootCommandExecutor = BoundedRootCommandExecutor(logger, rootAvailable = rootAvailable)
    private val structuredDeviceTools = AgentStructuredDeviceTools(
        context = context,
        logger = logger,
        root = rootCommandExecutor,
        rootAvailable = rootAvailable,
        foregroundAction = ::executeForegroundIntent,
    )
    private val imageTools = AgentImageTools(context, rootCommandExecutor, rootAvailable, imageBudgetProvider)
    private val siteSessions = SiteSessions.current(context)
    private val siteTools = SiteTools(context)
    private val siteTransport = WebHttpTransport(AgentHttpClient.client, siteSessions.cookieJar())
    private val siteOperations = SiteOperationRunner(
        context = context,
        browser = { if (browserSessionRef.isInitialized()) browserSessionRef.value else null },
        transport = { siteTransport },
    )
    private val webTools = AgentWebTools(
        transport = WebHttpTransport(AgentHttpClient.client, siteSessions.cookieJar()),
        sessions = siteSessions,
        localNetworkAccess = { LocalNetworkPermission.accessState(context).name.lowercase(Locale.ROOT) },
        runtimeConfig = { runBlocking { WebToolsSettingsRepository.resolveRuntimeConfig(context) } },
    )
    // 图片搜索不带登录态：搜索结果页与图床都不需要 cookie，独立传输通道也便于单独关闭。
    private val imageSearchTransport = WebHttpTransport(AgentHttpClient.client)
    private val imageSearchTools = ImageSearchTools(
        context,
        imageSearchTransport,
        runtimeConfig = { runBlocking { WebToolsSettingsRepository.resolveRuntimeConfig(context) } },
    )
    val terminalExecutionContext = LinuxEnvironmentSettingsRepository.current(context).terminalEnvironment.let { environment ->
        TerminalExecutionContext(
            linuxEnvironment = environment,
            linuxRootfsPath = LinuxEnvironmentPaths.rootfsDir(context, checkNotNull(environment.linuxDistribution)).absolutePath,
            sharedMounts = SharedFolderMounts.current(),
        )
    }
    private val terminalController = RootShellTerminalController(
        logger = logger,
        rootAvailable = rootAvailable,
        executionContext = terminalExecutionContext,
        backgroundJobs = TerminalRuntime.backgroundJobs(context),
        detachedSupervisor = DetachedTaskSupervisor(
            logger = logger,
            recordsFile = DetachedTaskSupervisor.defaultRecordsFile(context),
            linuxRootfsPath = terminalExecutionContext.linuxRootfsPath,
            linuxSharedMountsProvider = { SharedFolderMounts.current() },
            rootAvailable = rootAvailable,
        ),
        linuxSharedMountsProvider = { SharedFolderMounts.current() },
    )
    private val guiTools = GuiInteractionTools(
        context = context,
        logger = logger,
        deviceController = deviceController,
        screenObservationProvider = screenObservationProvider,
        requireContext = ::requireContext,
        activeDisplayId = { activeDisplayId },
        setActiveDisplayId = { activeDisplayId = it },
        isClosed = closed::get,
        checkCancellation = ::checkCancellation,
    )
    private val appLaunchTools = AppLaunchTools(
        logger = logger,
        requireContext = ::requireContext,
        rootAvailable = rootAvailable,
        virtualDisplayEnabled = virtualDisplayEnabled,
        lsposedAvailable = lsposedAvailable,
        activeDisplayId = { activeDisplayId },
        setActiveDisplayId = { activeDisplayId = it },
        checkCancellation = ::checkCancellation,
    )
    private val skillTools = AgentSkillTools(
        skillIndexService = skillIndexService,
        skillLoader = skillLoader,
        skillResourceReader = skillResourceReader,
        githubSkillSource = githubSkillSource,
        skillPackageInstaller = skillPackageInstaller,
        runAvailableSkillIds = runAvailableSkillIds,
        pendingSkillConflict = pendingSkillConflict,
        isClosed = closed::get,
    )

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        guiTools.clearObservation()
        if (browserSessionRef.isInitialized()) browserSessionRef.value.interruptAgentAction(browserRunId)
        webTools.close()
        imageSearchTransport.close()
        siteTransport.close()
        terminalController.interruptAll()
        deviceController.close()
        rootCommandExecutor.close()
        skillTools.close()
        guiControl?.close()
    }

    override fun execute(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        if (closed.get()) throw AgentRunCancelledException()
        val control = guiControl
        return if (control != null && AgentToolRequirements.requiresGuiControl(toolCall.name)) {
            control.withAction { generation -> executeLocal(toolCall, generation) }
        } else {
            executeLocal(toolCall, null)
        }
    }

    /**
     * 终端看不到 WebView 的 cookie：进终端前把已登录站点落成 Netscape 文件。
     *
     * 每次进终端前**重新读一遍** WebView 的 cookie（而不是用本次 run 开始时的快照）：
     * 页面刷新会让 cookie 续期，静态文件迟早过期。写失败只记日志，不谎报成功。
     */
    private fun refreshSiteCookies() {
        val fresh = SiteSessions.current(context)
        val files = SiteCookieExport.files(fresh)
        if (files.isEmpty()) return
        val writtenSites = mutableListOf<String>()
        val toolLayoutReady = EtaLayout.toolLayoutReady(context.filesDir)
        val homeLayoutReady = EtaLayout.homeLayoutReady(context.filesDir)
        val androidDir = if (toolLayoutReady || homeLayoutReady) {
            SiteCookieExport.androidDirV2(context.filesDir)
        } else {
            SiteCookieExport.ANDROID_DIR
        }
        files.forEach { file ->
            val path = SiteCookieExport.androidPath(file.siteId, androidDir)
            val ok = rootCommandExecutor.execute(
                command = buildString {
                    append("mkdir -p '").append(androidDir).append("' && ")
                    append("cat > '").append(path).append("' && ")
                    append("chmod 600 '").append(path).append("'")
                },
                timeoutMillis = SITE_COOKIE_EXPORT_TIMEOUT_MS,
                maxOutputBytes = 4 * 1024,
                input = file.content,
            ).ok
            if (ok) writtenSites += file.siteId
        }
        SiteCookieExport.warnIfNothingWritten(files.size, writtenSites.size)
        if (writtenSites.isEmpty()) return

        // 工具根或统一 home 就绪时，Linux /root/.eta/cookies 已 bind 到 androidDir，不再复制旧副本。
        if (toolLayoutReady || homeLayoutReady) return
        // legacy：把同一份文件放进 Linux rootfs 的 /root/.eta/cookies。
        val rootfsDir = if (terminalExecutionContext.linuxReady) {
            SiteCookieExport.rootfsCookieDir(terminalExecutionContext.linuxRootfsPath)
        } else {
            null
        }
        if (rootfsDir == null) {
            io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_cookie_rootfs_skipped") {
                "Linux 环境未就绪，/root/.eta/cookies 未写入（可用 /storage/emulated/0 或共享文件夹）"
            }
            return
        }
        val copies = writtenSites.joinToString(" && ") { siteId ->
            "cp -f '${SiteCookieExport.androidPath(siteId, androidDir)}' '$rootfsDir/$siteId.txt'"
        }
        val command = "mkdir -p '$rootfsDir' && $copies && chmod 600 '$rootfsDir'/*.txt"
        val ok = rootCommandExecutor.execute(
            command = command,
            timeoutMillis = SITE_COOKIE_EXPORT_TIMEOUT_MS,
            maxOutputBytes = 4 * 1024,
        ).ok
        if (!ok) {
            io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_cookie_rootfs_failed") {
                "写入 $rootfsDir 失败；仍可用共享存储中的 cookie 文件"
            }
        }
    }

    /**
     * 把 `site_<站点>_<操作>` 解析回具体操作并执行；找不到就明确说哪个站点、哪个操作。
     *
     * 卡片的 JSON 走 `command` 通道（和生图卡片同一条路），会话里能直接渲染图片墙/列表；
     * 文本仍放在 content 里给模型读。
     */
    private fun runSiteOperation(toolName: String, args: JSONObject): AgentModelClient.ToolResult {
        val operations = SiteCatalog.all(context).flatMap { it.operations }
        val matched = operations.firstOrNull { it.toolName() == toolName }
            ?: return textResult(
                errorResult(
                    code = "SITE_OPERATION_NOT_FOUND",
                    message = "没有这个站点操作：$toolName。可能是站点被删除或改了定义，先用 site_list 看看。",
                ),
            )
        val result = siteOperations.run(matched, args)
        val card = result.optJSONObject("card")
        return AgentModelClient.ToolResult(
            content = result.toString(),
            command = card?.let { SiteCardEnvelope.encode(matched.siteId, it) },
        )
    }

    /**
     * 试跑：用当前登录态真打一次，只回状态与预览，不落卡片。
     *
     * 导入完先用它验证「能不能取到数据」，避免装上了却一直是空结果。
     */
    private fun runSiteTest(args: JSONObject): String {
        val siteId = args.optString("site").trim()
        val operationName = args.optString("operation").trim()
        if (siteId.isEmpty() || operationName.isEmpty()) {
            return errorResult(code = "INVALID_ARGUMENT", message = "site 与 operation 都要给")
        }
        val operation = SiteCatalog.all(context)
            .firstOrNull { it.id == siteId }
            ?.operations?.firstOrNull { it.name == operationName }
            ?: return errorResult(
                code = "SITE_OPERATION_NOT_FOUND",
                message = "站点 $siteId 没有操作「$operationName」；先用 site_list 看可用工具",
            )
        val arguments = args.optJSONObject("arguments") ?: JSONObject()
        // dry_run 只拼请求不发；trace 真跑但逐步记录。两者都能在不反复改代码的前提下把定义调对。
        val dryRun = args.optBoolean("dry_run", false)
        val trace = args.optBoolean("trace", false)
        // 与界面「试跑」共用 SiteTester：两条路径必须给出同样结果，包括默认值的处理。
        val result = SiteTester.test(context, siteId, operationName, arguments, dryRun = dryRun, trace = trace)
        // 整份透传：诊断字段（output_note / image_state / image_failures / engine …）
        // 以前被白名单裁掉，模型和测试只能看到 message，等于把排查入口堵死。
        return JSONObject(result.toString()).apply {
            put("tool", "site_test")
            put("site", siteId)
            put("operation", operationName)
            put("declared_parameters", JSONObject(SiteArguments.defaults(operation)))
            put("required_parameters", JSONArray(SiteArguments.required(operation)))
        }.toString()
    }

    private fun executeLocal(
        toolCall: AgentModelClient.ToolCall,
        guiGeneration: Long?,
    ): AgentModelClient.ToolResult =
        runCatching {
            if (closed.get()) throw AgentRunCancelledException()
            val args = JSONObject(toolCall.argumentsJson.ifBlank { "{}" })
            if (toolCall.name in TERMINAL_TOOL_NAMES) refreshSiteCookies()
            if (AgentToolRequirements.find(toolCall.name) != null &&
                AgentToolRequirements.rootDenied(toolCall.name, args, rootAvailable())
            ) {
                return@runCatching textResult(errorResult("ROOT_REQUIRED", "此操作需要 Root 授权，本次未执行"))
            }
            if (!isToolEnabled(toolCall.name)) {
                return@runCatching AgentModelClient.ToolResult(
                    content = errorResult("TOOL_DISABLED", "工具 ${toolCall.name} 已在工具列表中关闭，本次未执行"),
                    sensitive = AgentSensitiveToolPolicy.isSensitive(toolCall.name),
                )
            }
            deviceToolPermissionError(toolCall.name)?.let { return@runCatching it }
            memoryToolPermissionError(toolCall.name)?.let { return@runCatching it }
            if (guiGeneration != null && !guiTools.matchesGeneration(guiGeneration)) {
                guiTools.clearObservation()
                if (AgentToolRequirements.requiresFreshObservation(toolCall.name)) {
                    return@runCatching textResult(
                        errorResult(
                            "NO_OBSERVATION",
                            "手机操作权已变化，请先调用 observe_screen 重新观察，再操作当前页面",
                        ),
                    )
                }
            }
            val preparation = if (AgentToolRequirements.hasForegroundIntentFallback(toolCall.name)) {
                ToolExecutionDecision.Allow
            } else {
                beforeToolExecution(toolCall.name)
            }
            when (val decision = preparation) {
                ToolExecutionDecision.Allow -> Unit
                is ToolExecutionDecision.Reject -> {
                    if (decision.code.startsWith("ACCESSIBILITY_")) guiTools.clearObservation()
                    return@runCatching textResult(
                        errorResult(
                            code = decision.code,
                            message = decision.message,
                        ),
                    )
                }
            }
            when (toolCall.name) {
                "site_list", "site_add", "site_set_enabled", "site_remove",
                "site_read", "site_update", "site_restore", "site_schema", "site_set_secret" ->
                    textResult(siteTools.execute(toolCall.name, args).toString())
                "site_test" -> textResult(runSiteTest(args))
                "capability_list", "capability_bind", "capability_unbind", "capability_test" ->
                    textResult(
                        io.github.mangi.eta.agent.site.CapabilityTools.execute(context, toolCall.name, args).toString(),
                    )
                "get_current_context" -> textResult(DeviceContextTool.current(context))
                "search_apps" -> textResult(appLaunchTools.searchApps(args))
                "launch_app" -> {
                    guiTools.clearObservation()
                    textResult(appLaunchTools.launchApp(args))
                }
                "present_to_user" -> {
                    guiTools.clearObservation()
                    textResult(appLaunchTools.presentToUser(args))
                }
                "open_uri" -> {
                    guiTools.clearObservation()
                    textResult(appLaunchTools.openUri(args))
                }
                "browser_use" -> browserUse(args, toolCall.id)
                "web_search_config", "fetch_url_config", "search_images_config" ->
                    // 网页工具关掉后仍允许写配置，等于把密钥和接口地址写进一个根本不会执行的后端。
                    if (!browserToolsEnabled()) {
                        textResult(errorResult("BROWSER_TOOLS_DISABLED", "请先启用网页搜索、读取与浏览器工具"))
                    } else {
                        textResult(WebToolsConfigTools.execute(context, toolCall.name, args).toString())
                    }
                // capability 接管：工具名相同但交给站点操作；没有接管者时走内置实现。
                "search_images" -> {
                    if (io.github.mangi.eta.agent.site.SiteCapabilities.providerOf(context, "search_images") != null) {
                        runSiteOperation(toolCall.name, args)
                    } else if (!browserToolsEnabled()) {
                        textResult(errorResult("BROWSER_TOOLS_DISABLED", "请先启用网页搜索、读取与浏览器工具"))
                    } else {
                        imageSearchResult(args)
                    }
                }
                "web_search", "fetch_url" -> {
                    if (io.github.mangi.eta.agent.site.SiteCapabilities.providerOf(context, toolCall.name) != null) {
                        runSiteOperation(toolCall.name, args)
                    } else if (!browserToolsEnabled()) {
                        textResult(errorResult("BROWSER_TOOLS_DISABLED", "请先启用网页搜索、读取与浏览器工具"))
                    } else {
                        textResult(webTools.execute(toolCall.name, args))
                    }
                }
                "observe_screen" -> guiTools.observeScreen(args, guiGeneration)
                "release_gui" -> {
                    guiTools.clearObservation()
                    guiControl?.release()
                    textResult(JSONObject().put("ok", true).put("tool", "release_gui").toString())
                }
                "tap" -> guiTools.afterAction(guiTools.tap(args))
                "tap_area" -> guiTools.afterAction(guiTools.tapArea(args))
                "tap_element" -> guiTools.afterAction(guiTools.tapElement(args))
                "long_press" -> guiTools.afterAction(guiTools.longPress(args))
                "long_press_element" -> guiTools.afterAction(guiTools.longPressElement(args))
                "swipe" -> guiTools.afterAction(guiTools.swipe(args))
                "scroll" -> guiTools.afterAction(guiTools.scroll(args))
                "scroll_element" -> guiTools.afterAction(guiTools.scrollElement(args))
                "type_text" -> guiTools.afterAction(guiTools.typeText(args))
                // 旧会话或旧入口仍可能请求这些工具名；保留执行路径，但不再出现在模型目录里。
                "input_text" -> guiTools.afterAction(guiTools.inputText(args))
                "replace_text" -> guiTools.afterAction(guiTools.replaceText(args))
                "clear_text" -> guiTools.afterAction(guiTools.clearText(args))
                "set_clipboard" -> textResult(guiTools.setClipboard(args))
                "get_clipboard" -> textResult(guiTools.getClipboard())
                "paste_text" -> guiTools.afterAction(guiTools.pasteText(args))
                "press_key" -> guiTools.afterAction(guiTools.pressKey(args))
                "wait" -> textResult(guiTools.waitMs(args))
                "wait_for_text" -> textResult(guiTools.waitForText(args))
                "wait_for_package" -> textResult(guiTools.waitForPackage(args))
                "open_system_panel" -> textResult(guiTools.openSystemPanel(args))
                in DEVICE_TOOL_NAMES ->
                    structuredDeviceTools.execute(toolCall.name, args)
                        ?: textResult(errorResult("UNKNOWN_TOOL", "未知设备工具"))
                "read_image" -> fileVisionTool { imageTools.readImage(args) }
                in AgentTerminalToolCatalog.names -> textResult(
                    terminalTool {
                        if (toolCall.name == "terminal" && args.optString("action").equals("check_root", ignoreCase = true)) {
                            checkRoot()
                        } else {
                            terminalController.executeTool(toolCall.name, args)
                        }
                    },
                )
                in AgentFileToolCatalog.names -> textResult(terminalTool { terminalController.fileTool(toolCall.name, args) })
                "memory_get" -> textResult(memoryGet(args))
                "memory_write" -> textResult(memoryWrite(args))
                "skills_list" -> textResult(skillTools.list(args))
                "skills_read" -> textResult(skillTools.read(args))
                "skills_read_resource" -> textResult(skillTools.readResource(args))
                "skills_list_curated" -> textResult(skillTools.listCurated())
                "skills_inspect_github" -> textResult(skillTools.inspectGitHub(args))
                "skills_install_from_github" -> textResult(skillTools.installFromGitHub(args))
                else -> if (toolCall.name.startsWith("site_")) {
                    runSiteOperation(toolCall.name, args)
                } else textResult(
                    errorResult(
                        code = "UNKNOWN_TOOL",
                        message = "未知工具：${toolCall.name}",
                    ),
                )
            }
        }.getOrElse { throwable ->
            if (throwable is AgentRunCancelledException) throw throwable
            textResult(
                errorResult(
                    code = when (throwable) {
                        is InvalidToolArgumentException, is JSONException -> "INVALID_ARGUMENT"
                        is DeviceControlUnavailableException -> "ACCESSIBILITY_UNAVAILABLE"
                        is ActiveDisplayUnavailableException -> "DISPLAY_UNAVAILABLE"
                        else -> "TOOL_ERROR"
                    },
                    // 不要回 simpleName：Release 会把它混淆成 `v57`，用户和模型都看不出哪儿错了。
                    message = throwable.message?.takeIf { it.isNotBlank() }
                        ?: throwable.cause?.message?.takeIf { it.isNotBlank() }
                        ?: "工具执行失败，详见应用日志",
                ),
            )
        }.let { result ->
            if (result.sensitive || !AgentSensitiveToolPolicy.isSensitive(toolCall.name)) {
                result
            } else {
                result.copy(sensitive = true)
            }
        }

    private fun executeForegroundIntent(toolName: String, action: () -> JSONObject): JSONObject {
        fun execute(): JSONObject {
            if (closed.get()) throw AgentRunCancelledException()
            if (!isToolEnabled(toolName)) {
                return JSONObject(errorResult("TOOL_DISABLED", "工具 $toolName 已在工具列表中关闭，本次未执行"))
            }
            deviceToolPermissionError(toolName)?.let { return JSONObject(it.content) }
            return when (val decision = beforeToolExecution(toolName)) {
                ToolExecutionDecision.Allow -> {
                    guiTools.clearObservation()
                    action()
                }
                is ToolExecutionDecision.Reject -> JSONObject(errorResult(decision.code, decision.message))
            }
        }
        return guiControl?.withAction { execute() } ?: execute()
    }

    private fun deviceToolPermissionError(
        toolName: String,
    ): AgentModelClient.ToolResult? {
        val error = when {
            toolName in DEVICE_DIRECT_TOOL_NAMES && !deviceDirectToolsEnabled() ->
                "DEVICE_DIRECT_TOOLS_DISABLED" to "请先启用设备直达工具"
            toolName in DEVICE_SENSITIVE_READ_TOOL_NAMES && !deviceSensitiveReadToolsEnabled() ->
                "DEVICE_SENSITIVE_READ_TOOLS_DISABLED" to "请先允许读取敏感设备信息"
            toolName in DEVICE_SENSITIVE_ACTION_TOOL_NAMES && !deviceSensitiveActionToolsEnabled() ->
                "DEVICE_SENSITIVE_ACTION_TOOLS_DISABLED" to "请先允许敏感设备操作"
            else -> null
        } ?: return null
        return AgentModelClient.ToolResult(
            content = errorResult(error.first, error.second),
            sensitive = toolName in DEVICE_SENSITIVE_READ_TOOL_NAMES ||
                toolName in DEVICE_SENSITIVE_ACTION_TOOL_NAMES,
        )
    }

    private fun terminalTool(block: () -> String): String {
        if (!terminalToolsEnabled()) {
            return errorResult("TERMINAL_TOOLS_DISABLED", "请先启用终端/文件工具")
        }
        return block()
    }

    private fun fileVisionTool(block: () -> AgentModelClient.ToolResult): AgentModelClient.ToolResult {
        if (!terminalToolsEnabled()) {
            return textResult(errorResult("TERMINAL_TOOLS_DISABLED", "请先启用终端/文件工具"))
        }
        return block()
    }

    private fun memoryToolPermissionError(toolName: String): AgentModelClient.ToolResult? {
        if (toolName == "memory_write" && !memoryWritable) {
            return AgentModelClient.ToolResult(
                content = errorResult("REAL_MEMORY_READ_ONLY", "角色会话的现实记忆只读；剧情请使用角色记忆工具"),
                sensitive = true,
            )
        }
        if (toolName !in MEMORY_TOOL_NAMES || memoryToolsEnabled()) return null
        return AgentModelClient.ToolResult(
            content = errorResult("MEMORY_DISABLED", "记忆已在设置中关闭"),
            sensitive = true,
        )
    }

    private fun memoryGet(args: JSONObject): String = try {
        val result = AgentMemoryRepository.read(
            query = args.optString("query").takeIf(String::isNotBlank),
            startLine = args.optInt("start_line", 1),
            maxChars = args.optInt("max_chars", 12_000),
        )
        JSONObject()
            .put("ok", true)
            .put("revision", result.snapshot.revision)
            .put("bytes", result.snapshot.byteSize)
            .put("line_count", result.snapshot.lineCount)
            .put("start_line", result.startLine ?: JSONObject.NULL)
            .put("end_line", result.endLine ?: JSONObject.NULL)
            .put("matched_lines", result.matchedLines)
            .put("has_more", result.hasMore)
            .put("content", result.content)
            .toString()
    } catch (failure: AgentMemoryException) {
        errorResult(failure.code, failure.message ?: "记忆读取失败")
    }

    private fun memoryWrite(args: JSONObject): String = try {
        val revision = args.getString("revision")
        val mutation = when (args.getString("mode")) {
            "replace_range" -> AgentMemoryMutation.ReplaceRange(
                revision = revision,
                startLine = args.getInt("start_line"),
                endLine = args.getInt("end_line"),
                content = args.requiredText("content"),
            )
            "append" -> AgentMemoryMutation.Append(
                revision = revision,
                content = args.requiredText("content"),
            )
            "clear" -> AgentMemoryMutation.Clear(revision)
            else -> error("不支持的记忆写入模式")
        }
        when (val result = AgentMemoryRepository.mutate(mutation)) {
            is AgentMemoryWriteResult.Success -> JSONObject()
                .put("ok", true)
                .put("revision", result.snapshot.revision)
                .put("bytes", result.snapshot.byteSize)
                .put("line_count", result.snapshot.lineCount)
                .toString()
            is AgentMemoryWriteResult.Conflict -> JSONObject()
                .put("ok", false)
                .put("code", "MEMORY_CONFLICT")
                .put("message", "记忆已发生变化，请先调用 memory_get 获取最新内容")
                .put("revision", result.snapshot.revision)
                .put("bytes", result.snapshot.byteSize)
                .put("line_count", result.snapshot.lineCount)
                .toString()
        }
    } catch (failure: AgentMemoryException) {
        errorResult(failure.code, failure.message ?: "记忆写入失败")
    }

    private fun browserUse(args: JSONObject, toolCallId: String): AgentModelClient.ToolResult {
        if (!browserToolsEnabled()) {
            return textResult(errorResult("BROWSER_TOOLS_DISABLED", "请先启用网页浏览工具"))
        }
        val result = browserSessionRef.value.execute(
            context = context,
            args = args,
            runId = browserRunId,
            toolCallId = toolCallId,
            checkCancellation = { if (closed.get()) throw AgentRunCancelledException() },
        )
        return AgentModelClient.ToolResult(
            content = result.content,
            images = result.images.map { image ->
                AgentModelClient.ModelImage(
                    reference = image.dataUrl,
                    mimeType = image.mimeType,
                    bytes = image.bytes,
                    width = image.width,
                    height = image.height,
                    source = "agent_browser",
                    preserveOriginal = true,
                )
            },
        )
    }

    private fun checkRoot(): String {
        val probe = RootAccess.request(requireContext())
        runBlocking {
            while (probe.isActive && !closed.get()) delay(100)
        }
        if (closed.get()) return errorResult("CANCELLED", "已取消等待 Root 检测")
        val state = RootAccess.state.value
        return JSONObject().put("ok", true).put("tool", "terminal").put("action", "check_root")
            .put("root_available", state.isGranted).put("status", state.status.name.lowercase(Locale.ROOT))
            .put("checking", state.isChecking).put("su_present", state.suPresent)
            .put("uid", if (state.isGranted) 0 else JSONObject.NULL)
            .put(
                "message",
                if (state.isGranted) {
                    "已确认 Root 授权；后续新命令默认使用 Root"
                } else {
                    "尚未确认 Root 授权；请根据 status 检查授权或检测结果，默认 user 不表示终端不支持 Root"
                },
            )
            .toString()
    }

    private fun checkCancellation() {
        if (closed.get() || Thread.currentThread().isInterrupted) throw AgentRunCancelledException()
    }

    private fun requireContext(): Context =
        AgentAppContext.resolve()
            ?: error("无法获取 Android 进程 Context")

    private fun errorResult(code: String, message: String): String =
        JSONObject()
            .put("ok", false)
            .put("code", code)
            .put("message", message)
            .toString()

    private fun textResult(content: String): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(content)

    /**
     * 图片搜索：卡片走 command 通道（和生图卡片同一条路），会话里直接出图墙。
     *
     * 模型读 content 里的 items（标题/来源/本地路径），用户看 command 里的卡片；
     * 失败时把 code 原样交出去，不吞。
     */
    private fun imageSearchResult(args: JSONObject): AgentModelClient.ToolResult {
        val result = imageSearchTools.search(args)
        val card = result.optString("card").takeIf { it.isNotBlank() }
        val content = JSONObject(result.toString()).apply { remove("card") }
        return AgentModelClient.ToolResult(content = content.toString(), command = card)
    }

    private companion object {
        const val SITE_COOKIE_EXPORT_TIMEOUT_MS = 5_000L

        val TERMINAL_TOOL_NAMES = setOf("terminal", "terminal_job", "terminal_daemon")

        val DEVICE_DIRECT_TOOL_NAMES = AgentPhoneToolCatalog.direct + setOf(
            "set_alarm",
            "set_timer",
            "device_status",
            "inspect_app",
            "network_info",
            "top_memory_apps",
            "top_storage_apps",
            "media_control",
            "set_volume",
        )
        val DEVICE_SENSITIVE_READ_TOOL_NAMES = PersonalSearchTools.names + AgentPhoneToolCatalog.reads + setOf(
            "search_notes", "search_system_memories",
            "get_setting",
            "wifi_credentials",
            "recent_notifications",
            "search_notification_history",
            "recent_app_activity",
            "app_usage_summary",
            "get_current_location",
            "get_device_environment",
            "list_alarms",
            "list_active_timers",
            "search_clipboard_history",
            "get_health_summary",
            "read_sms_code",
            "get_logcat",
            "search_media",
            "search_audio",
            "search_recordings",
            "search_files",
            "search_calendar_events",
            "search_contacts",
            "search_call_history",
            "search_messages",
            "search_downloads",
            "search_coloros_notes",
            "search_coloros_recordings",
            "search_recording_summaries",
            "search_coloros_memories",
            "search_saved_places",
            "search_personal_orders",
            "search_qq_chat_images",
            "search_wechat_chat_images",
        )
        val DEVICE_SENSITIVE_ACTION_TOOL_NAMES = AgentPhoneToolCatalog.writes + setOf(
            "set_setting",
            "set_device_state",
            "app_state_control",
        )
        val DEVICE_TOOL_NAMES =
            DEVICE_DIRECT_TOOL_NAMES + DEVICE_SENSITIVE_READ_TOOL_NAMES +
                DEVICE_SENSITIVE_ACTION_TOOL_NAMES
        val MEMORY_TOOL_NAMES = setOf("memory_get", "memory_write")
    }
}
