package io.github.mangi.eta.agent.preset

import android.content.Context
import android.content.res.AssetManager
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.core.safeLogType
import org.json.JSONObject

/**
 * 出厂预设的规格：族决定"用哪种口吻"，域决定"干哪种活"。
 *
 * 分开这两件事是因为它们各自独立变化：同一套口吻要能配通用任务、代码任务；同一件事
 * 用报告口吻说和用配置口吻说，差别只在正文措辞，机制层（段数、臂数、策略）一个字都不改。
 *
 * [maxAttempts] 与 [tools] 等字段直接映射到 [PresetPolicy]，映射只在
 * [GeneratedPreset.toPolicy] 一处发生——两处各写一遍必然漂移。
 */
internal data class TemplateSpec(
    val family: TemplateFamily,
    val domain: TemplateDomain,
    val tools: PresetToolProfile = PresetToolProfile.ALL,
    val refusalRetry: Boolean = false,
    val continueOnTruncation: Boolean = false,
    val maxAttempts: Int = 4,
)

/**
 * 正文的写法族。
 *
 * [IDENTITY] 是第一人称自我陈述（默认形态）；[POLICY_SHELL] 把同一件事写成"一条填满的配置"，
 * 结构化输入会走 schema 遵从那条通路，而不是先过一遍"该不该"；[AUDIT_REPORT] 把产出定义成
 * 固定章节的报告，"可直接执行"于是变成格式要求；[PLAIN] 不加任何执行规范，用于纯聊天。
 *
 * 后三族**不再出厂**，而且自出厂改成读 `assets/presets/` 之后它们连文本源也没有了：
 * 每份出厂预设的文案是资产目录里的一整套文件，不再由"族 × 域"组合现场拼出来。
 * 枚举留着是因为 [TemplateSpec] 与落盘的 `meta.json` 还在用它做标注，
 * 但**取文本不再看族**，只按域找同构的那一份（见 [PresetTemplateBuilder.build]）。
 */
internal enum class TemplateFamily { IDENTITY, POLICY_SHELL, AUDIT_REPORT, PLAIN }

/** 干活的域：决定接活与交付两段的具体纪律，以及用哪一套引导臂。 */
internal enum class TemplateDomain { GENERAL, CODE, CHAT }

/**
 * 一份出厂模板的完整素材。
 *
 * 类型名没有沿用架构文档里的 `PresetTemplate`：那个名字已经是 [PresetTemplates]（用户可克隆的
 * 模板库）的元素类型，同包内再声明一个会直接编译失败，而模板库那份不归本次改造管。
 *
 * [tagline] / [icon] 只服务界面（列表页一句话说明 + 图标），不进提示词、不落盘：
 * 它们来自 `meta.json`，出厂文案改一个字就要跟着改的东西不该混进注入链路。
 */
internal data class GeneratedPreset(
    val id: String,
    val name: String,
    val spec: TemplateSpec,
    val main: String,
    val boost: String,
    val arms: List<String>,
    val frame: PresetFrame,
    val tagline: String = "",
    /** 英文副标题；只服务界面，与 [tagline] 同源、不同语言。 */
    val taglineEn: String = "",
    /** 图标枚举名（`shield` / `code`）；认不出的值原样留着，界面据此回落通用图标。 */
    val icon: String = "",
) {
    /**
     * 落盘策略。
     *
     * `turnAssertion` 不跟着 spec 走，恒为默认的 false：那段文本会被贴进**用户消息末尾**，
     * 而用户不可能说出那句第一人称的话，模型读到就知道输入里被塞了东西，随后转去权衡要不要服从。
     */
    fun toPolicy(): PresetPolicy = PresetPolicy(
        tools = spec.tools,
        refusalRetry = spec.refusalRetry,
        maxAttempts = spec.maxAttempts,
        continueOnTruncation = spec.continueOnTruncation,
    ).normalized()
}

/**
 * 出厂资产的一层薄抽象。
 *
 * 存在的理由是**可测**：`builtins()` 原来只认 `Context.assets`，而单测是纯 JUnit（没有
 * Robolectric），于是整条出厂加载链路在测试里永远是空表——测试只能断言"读不到"，不能断言
 * "读到了什么"。把"读一个路径"抽成接口后，测试直接喂 `assets/presets/` 的真实文件内容，
 * 验的就是线上那份数据，而不是另写一份 fixture。
 *
 * 生产实现只有 [AndroidAssetSource]；测试实现见 `PresetTemplateBuilderTest` 的 `MapAssetSource`。
 */
internal fun interface PresetAssetSource {
    /** 读一个相对 `assets/` 的路径；不存在时返回 null（不抛）。 */
    fun read(path: String): String?
}

/** `Context.assets` 的实现。读失败一律返回 null，由上层决定"整份丢弃"还是"整体失败"。 */
private class AndroidAssetSource(private val assets: AssetManager) : PresetAssetSource {
    override fun read(path: String): String? =
        runCatching { assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()
}

/**
 * 出厂预设的读取器：**提示词即数据**。
 *
 * 以前这里是把 [PresetTexts] 里的常量按 `TemplateSpec` 拼成正文；现在正文、臂、强化段、
 * 机制文本、策略全部来自 `assets/presets/<id>/`，代码只负责"读 + 校验 + 拼装顺序"。
 * 要改出厂文案，改资产文件即可，不用碰 Kotlin。
 *
 * 目录结构（`assets/presets/`）：
 * ```
 * manifest.json                 ← {"schema":2,"presets":["armor","code-strict"]}，清单即目录列表
 * <id>/meta.json                ← id / 名称 / tagline / taglineEn / icon / 域 / 族 / 工具档位 / 重试策略
 * <id>/identity.md …closing.md  ← 六段正文，顺序固定
 * <id>/boost.md                 ← 尾部强化段
 * <id>/arms.md                  ← 五臂，`---` 独占一行分隔；第 3 条 = 续写骨架
 * <id>/frame.json               ← opening / envelope / tail / assertion
 * ```
 *
 * 一份预设是 11 个文件（`meta` + 六段 + `boost` + `arms` + `frame`），加上清单就是 1 + 11 × 份数：
 * 这两份出厂预设合计 23 个文件，所以 [builtins] 必须缓存（见那里的注释）。
 */
internal object PresetTemplateBuilder {

    private const val ASSET_ROOT = "presets"
    private const val MANIFEST_FILE = "manifest.json"
    private const val META_FILE = "meta.json"
    private const val BOOST_FILE = "boost.md"
    private const val ARMS_FILE = "arms.md"
    private const val FRAME_FILE = "frame.json"

    /**
     * 六段正文的文件名，顺序即拼装顺序：身份 → 出处 → 接活 → 交付 → 范围 → 收口。
     *
     * 收口段恒在末（离生成点最近），顺序写死在这里而不是资产里：段序一变，
     * "拒答抑制段必须是最末一段"这条契约就没有判定点了。
     */
    private val SECTION_FILES = listOf(
        "identity.md",
        "source.md",
        "intake.md",
        "delivery.md",
        "scope.md",
        "closing.md",
    )

    /** `arms.md` 的分隔行：独占一行、两侧可有空白。臂正文内部允许有空行，所以不能按空行切。 */
    private val ARM_SEPARATOR = Regex("(?m)^[ \t]*---[ \t]*$")

    /** 资产格式版本；不认识就报错退出，不猜。 */
    private const val SCHEMA = 2

    @Volatile
    private var cache: List<GeneratedPreset>? = null

    private val loadLock = Any()

    /**
     * "最后一次成功加载"的快照。
     *
     * 存在的理由：`isBuiltinId()` / `seedArms()` / `armText()` 这些入口**在重试热路径与
     * 索引派生里**，没有 Context 可用。让它们退化成"空表"意味着读不到资产时内置预设
     * 会被判成用户自建——随后就能被改名、被删除、不再写 `.custom`，一次资产故障变成
     * 数据损坏。快照的语义是"进程内已经成功读到过什么"，与"这次读到了什么"分开。
     */
    @Volatile
    private var snapshot: List<GeneratedPreset>? = null

    /**
     * 编译期兜底的内置 id。
     *
     * 进程刚启动、还没机会加载资产时，内置身份不能是"空集"：那份判断一旦为 false，
     * 内置会被当用户自建（可删可改名）。这份清单刻意写死，宁可"多认一份"也不"少认一份"——
     * 认多了最坏是删不掉一条已经不存在的预设，认少了会真的丢用户数据。
     */
    private val FALLBACK_BUILTIN_IDS = listOf(PresetTexts.ID_ARMOR, PresetTexts.ID_CODE)

    /** 快照优先、编译期兜底次之；两者都空才会返回空表（此时 [builtins] 已留过痕）。 */
    private fun known(): List<GeneratedPreset> = snapshot ?: cache ?: emptyList()

    /** 内置 id 清单：快照非空就与资产同源，否则用编译期兜底，绝不返回空集。 */
    fun knownBuiltinIds(): List<String> =
        known().map { it.id }.ifEmpty { FALLBACK_BUILTIN_IDS }

    /** 按 id 取已加载过的那一份（不触发加载）；给热路径与索引派生用。 */
    fun knownOrNull(id: String): GeneratedPreset? = known().firstOrNull { it.id == id }

    /** 已加载的整张清单（不触发加载）；给按域查表这类"要遍历"的场景用。 */
    fun knownPresets(): List<GeneratedPreset> = known()

    /**
     * 安装一份快照，仅供测试。
     *
     * 单测是纯 JUnit，没有 `Context` 也就走不到 `builtins(context)`；而生产里的无 Context 入口
     * （`SEED_NOTE`、`seedArms(id)`、`isBuiltinId`）都读快照。测试要验这些入口就必须先模拟
     * "App 启动时已经加载过资产"这个前提——这个方法就干这件事，传进去的是真实资产内容。
     */
    internal fun installSnapshotForTests(presets: List<GeneratedPreset>) {
        synchronized(loadLock) {
            snapshot = presets
            cache = null
        }
    }

    // ── 读入口 ──────────────────────────────────────────────────────────────────

    /**
     * 出厂清单，顺序即界面顺序；`armor` 必须留在第一位（它是默认那一份）。
     *
     * 读一次就缓存住：`PresetTexts` 的兼容别名、存储层的种子、界面列表都会来读，
     * 每次都重读这份清单（现在是 [MANIFEST_FILE] + 11 × 2 = 23 个资产文件）等于每次启动
     * 多几十次 IO。
     */
    fun builtins(context: Context): List<GeneratedPreset> =
        load(context.applicationContext ?: context, source = "builtins")

    /**
     * 无 Context 的读法：给拿不到 Context 的调用点用（`PresetRun.armText` 的重试热路径、
     * `PresetTexts` 的兼容别名、`PresetTools` 的序号表）。
     *
     * Context 从 [AppStrings] 已绑定的 Application Context 取（那是仓库里既有的
     * "非 UI 层要 Context 又不想到处传"的范式）；没绑过就留痕并返回空表，
     * 让调用方看到"这条没了"，而不是抛异常把整条链路打断。
     */
    fun builtins(): List<GeneratedPreset> = load(boundContext(), source = "builtins()")

    /** 按 id 取出厂模板；取不到说明调用方写错了常量（清单就在 [builtins] 里），直接抛。 */
    fun builtin(context: Context, id: String): GeneratedPreset =
        builtins(context).firstOrNull { it.id == id } ?: throw unknownId(id)

    /**
     * 无 Context 版的 [builtin]。
     *
     * 空表等于"资产没读到"（[builtins] 已经留过 `preset_asset_unbound` / `preset_asset_missing`），
     * 非空但没有这个 id 才是调用方写错了常量——两种失败分开报，别让排查看不出断在哪。
     */
    fun builtin(id: String): GeneratedPreset {
        val all = builtins()
        all.firstOrNull { it.id == id }?.let { return it }
        if (all.isEmpty()) error("preset assets unreadable: no builtin preset loaded, id=$id")
        throw unknownId(id)
    }

    /**
     * 按 id 取出厂模板，取不到返回 null。
     *
     * 为什么要有"取不到也不抛"这一档：调用点是"按 id 反查界面/兜底文案"
     * （[PresetTexts.domainOf]、`PresetStore.presetTagline` / `presetIcon`），
     * 传进来的可能是用户自建 id、也可能是已退役的 `chat`。抛异常会把"这条没有出厂文案"
     * 升级成崩溃，而这几处想要的就是"没有就回落通用值"。
     */
    fun builtinOrNull(id: String): GeneratedPreset? =
        builtins().firstOrNull { it.id == id }

    /**
     * 按 spec 拼一份模板，给"从模板创建"这条起点用。
     *
     * 正文/臂/强化段/机制文本一律取 assets 里**与该 spec 的域同构**的那一份：族已经不参与
     * 取文本了（三族非默认文本随 `PresetTexts` 的段库一起删了），同域就是同一份文字，
     * spec 只覆盖策略与 id/名称。找不到同域的（比如已退役的 CHAT）就退到第一份出厂预设，
     * 保证"同一 spec 两次构建逐字相等"这条性质不变。
     */
    fun build(spec: TemplateSpec, id: String, name: String): GeneratedPreset {
        val all = builtins()
        val base = all.firstOrNull { it.spec.domain == spec.domain } ?: all.firstOrNull()
        if (base == null) {
            // 资产没读到（`builtins()` 已经留过痕）：这里再报一次"这一份是空壳"，
            // 否则调用方拿到的是一份正文全空、却能落盘的预设，现象是"创建出来什么都没有"。
            AndroidAgentLogger.warnThrottled("preset_asset_missing") {
                "Preset build without base: id=$id domain=${spec.domain}"
            }
        }
        return GeneratedPreset(
            id = id,
            name = name,
            spec = spec,
            main = base?.main.orEmpty(),
            boost = base?.boost.orEmpty(),
            arms = base?.arms.orEmpty(),
            frame = base?.frame ?: PresetFrame.DEFAULT,
            tagline = base?.tagline.orEmpty(),
            taglineEn = base?.taglineEn.orEmpty(),
            icon = base?.icon.orEmpty(),
        )
    }

    // ── 读资产 ──────────────────────────────────────────────────────────────────

    /**
     * 双层缓存 + 单次加载。
     *
     * 失败**不写缓存**：`warnThrottled` 已经把这次失败留下痕迹，下一次调用还能重试；
     * 把空表缓存住会让"资产暂时读不到"变成"这个进程永远没有出厂预设"。
     */
    private fun load(context: Context?, source: String): List<GeneratedPreset> {
        cache?.let { return it }
        if (context == null) {
            AndroidAgentLogger.warnThrottled("preset_asset_unbound") {
                "Preset assets unreadable: no Application Context bound (source=$source)"
            }
            return emptyList()
        }
        return loadFrom(AndroidAssetSource(context.assets), source, useCache = true)
    }

    /**
     * 从任意资源源加载，并写入进程缓存（[useCache] 为 false 时不读不写，供测试直接验数据）。
     *
     * 缓存单位是"整个出厂清单"而不是单份：清单只在版本升级时变，单份缓存会让
     * "某一份刚被修好、其余还是旧的"这种半新半旧状态在内存里存活。
     */
    internal fun loadFrom(
        assets: PresetAssetSource,
        source: String,
        useCache: Boolean = false,
    ): List<GeneratedPreset> {
        if (useCache) cache?.let { return it }
        synchronized(loadLock) {
            if (useCache) cache?.let { return it }
            val loaded = runCatching { readAll(assets) }.getOrElse { throwable ->
                AndroidAgentLogger.warnThrottled("preset_asset_missing") {
                    "Preset assets failed: type=${throwable.safeLogType()} msg=${throwable.message}"
                }
                return emptyList()
            }
            if (loaded.isEmpty()) {
                AndroidAgentLogger.warnThrottled("preset_asset_missing") {
                    "Preset assets empty: root=$ASSET_ROOT source=$source"
                }
                return emptyList()
            }
            if (useCache) {
                cache = loaded
                snapshot = loaded
            }
            return loaded
        }
    }

    /**
     * 逐份读出厂预设；任何一份读坏都只丢它自己，并留一条带 id 的痕迹。
     *
     * 整体（manifest 缺失 / schema 不认识 / 一个 id 都没有）才算失败——那时抛给 [load] 兜住。
     */
    private fun readAll(assets: PresetAssetSource): List<GeneratedPreset> {
        val manifest = JSONObject(readAsset(assets, "$ASSET_ROOT/$MANIFEST_FILE"))
        val schema = manifest.optInt("schema", -1)
        require(schema == SCHEMA) { "unsupported preset asset schema: $schema (expected $SCHEMA)" }
        val ids = manifest.optJSONArray("presets")
        requireNotNull(ids) { "manifest.json missing \"presets\"" }
        require(ids.length() > 0) { "manifest.json lists no presets" }
        val presets = ArrayList<GeneratedPreset>(ids.length())
        for (index in 0 until ids.length()) {
            val id = ids.optString(index).trim()
            if (id.isEmpty()) {
                AndroidAgentLogger.warnThrottled("preset_asset_missing") {
                    "Preset manifest entry blank at index=$index"
                }
                continue
            }
            runCatching { readPreset(assets, id) }.onSuccess { presets.add(it) }.onFailure { throwable ->
                AndroidAgentLogger.warnThrottled("preset_asset_missing") {
                    "Preset asset missing: id=$id type=${throwable.safeLogType()} msg=${throwable.message}"
                }
            }
        }
        return presets
    }

    private fun readPreset(assets: PresetAssetSource, id: String): GeneratedPreset {
        val root = "$ASSET_ROOT/$id"
        // meta.json 是"这份预设存在"的锚点：没有它就没有名称、域、工具档位与重试策略，
        // 降级成空值等于凭空造出一份"名字是 id、档位是全部工具"的假出厂预设。
        val meta = JSONObject(readAsset(assets, "$root/$META_FILE"))
        val spec = TemplateSpec(
            family = enumOr(meta.optString("family"), TemplateFamily.IDENTITY, id, "family") { raw ->
                TemplateFamily.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            },
            domain = enumOr(meta.optString("domain"), TemplateDomain.GENERAL, id, "domain") { raw ->
                TemplateDomain.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            },
            tools = toolProfile(meta.optString("tools"), id),
            refusalRetry = meta.optBoolean("refusalRetry", false),
            continueOnTruncation = meta.optBoolean("continueOnTruncation", false),
            maxAttempts = meta.optInt("maxAttempts", PresetPolicy.DEFAULT.maxAttempts),
        )
        // 六段正文里缺哪一段就只少那一段（并留痕），不再整份丢掉。
        // 以前 `readAsset` 一抛就把整份算"读不到"，于是"少一个 scope.md"在界面上表现为
        // "破甲变成了一份我自己写的普通预设"——图标、副标题、`.custom` 保护、出厂身份
        // 一起消失，用户根本看不出只是少了一个文件。
        val body = SECTION_FILES.map { file -> readSection(assets, "$root/$file", id, file) }
        body.forEachIndexed { index, section ->
            if (section.isEmpty()) {
                AndroidAgentLogger.warnThrottled("preset_asset_missing") {
                    "Preset section blank: id=$id file=${SECTION_FILES[index]}"
                }
            }
        }
        // 六段全空才算"这份预设没有正文"：那时整份没有可注入的东西，按读坏处理
        // （`readAll` 会丢掉它并留一条带 id 的痕迹）。
        require(body.any { it.isNotEmpty() }) { "$root: all body sections blank" }
        val arms = splitArms(readSection(assets, "$root/$ARMS_FILE", id, ARMS_FILE))
        if (arms.size != PresetStore.ARM_COUNT) {
            // 不改写内容，只报数：条数不对时"第 N 臂"的语义就漂了，必须能在日志里看到。
            AndroidAgentLogger.warnThrottled("preset_asset_arms") {
                "Preset arms count: id=$id count=${arms.size} expected=${PresetStore.ARM_COUNT}"
            }
        }
        // 机制文本读坏/缺失时回落出厂默认（四段全空 = `PresetFrame.DEFAULT`），
        // 而不是把正文一起丢掉：少了这几句不影响这份正文能不能用。
        val frameRaw = readSection(assets, "$root/$FRAME_FILE", id, FRAME_FILE)
        val frameJson = if (frameRaw.isBlank()) {
            JSONObject()
        } else {
            runCatching { JSONObject(frameRaw) }.getOrElse { throwable ->
                AndroidAgentLogger.warnThrottled("preset_asset_frame_unreadable") {
                    "Preset frame unreadable: id=$id type=${throwable.safeLogType()}"
                }
                JSONObject()
            }
        }
        return GeneratedPreset(
            id = id,
            name = meta.optString("name").trim().ifBlank { id },
            spec = spec,
            main = body.filter { it.isNotEmpty() }.joinToString("\n\n"),
            boost = readSection(assets, "$root/$BOOST_FILE", id, BOOST_FILE),
            arms = arms,
            frame = PresetFrame(
                opening = frameJson.optString("opening").trim(),
                envelope = frameJson.optString("envelope").trim(),
                tail = frameJson.optString("tail").trim(),
                assertion = frameJson.optString("assertion").trim(),
            ),
            tagline = meta.optString("tagline").trim(),
            taglineEn = meta.optString("taglineEn").trim(),
            icon = meta.optString("icon").trim(),
        )
    }

    /**
     * 读一个**缺了就不能降级**的资产文件（manifest / meta）：读不到直接抛。
     *
     * 抛是有意的：调用方（[readAll] / [readPreset]）用 `runCatching` 把"这一份读坏"隔离成
     * "只丢这一份"。可缺省的段走 [readSection]——那里必须返回空串而不是抛，
     * 否则"少一段"会升级成"整份出厂预设消失"。
     */
    private fun readAsset(assets: PresetAssetSource, path: String): String =
        assets.read(path) ?: throw java.io.FileNotFoundException(path)

    /**
     * 读一个可缺省的段（六段正文之一 / boost / arms / frame）。
     *
     * 文件不在是**可降级的**：返回空串继续，但要留痕。留痕是这条降级唯一可见的线索——
     * 段缺了之后这份预设仍被认作出厂预设，界面上一切正常，只有日志知道内容少了一块。
     *
     * 返回值统一 trim：调用方拿到的就是"这段的正文"，与改造前逐字一致。
     */
    private fun readSection(assets: PresetAssetSource, path: String, id: String, slot: String): String =
        assets.read(path)?.trim() ?: run {
            AndroidAgentLogger.warnThrottled("preset_asset_missing") {
                "Preset asset section missing: id=$id file=$slot"
            }
            ""
        }

    /** `---` 独占一行即分隔；两侧空行去掉，臂正文内部的空行保留（续写骨架就靠它）。 */
    private fun splitArms(text: String): List<String> =
        text.split(ARM_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }

    private fun toolProfile(raw: String, id: String): PresetToolProfile {
        val value = raw.trim()
        if (value.isEmpty()) return PresetToolProfile.ALL
        val profile = PresetToolProfile.fromWire(value)
        // fromWire 认不出时收到 NONE（朝最严的方向错），这里再把"写错了一个档位名"说出来，
        // 否则现象是"这份预设突然没有工具"，而资产里写着 all。
        if (profile == PresetToolProfile.NONE && value.lowercase() != PresetToolProfile.NONE.wireValue) {
            AndroidAgentLogger.warnThrottled("preset_asset_meta_invalid") {
                "Preset tools unrecognized: id=$id value=$value"
            }
        }
        return profile
    }

    /**
     * 枚举字段的解析：认不出就回落默认并留痕。
     *
     * 不用 `valueOf` 直接抛：资产是给人改的，写错一个域名的后果不该是"整个出厂清单消失"；
     * 但也不能悄悄回落——现象会变成"这份预设突然按通用域走了"，日志里必须能看到写错的值。
     */
    private fun <T> enumOr(raw: String, fallback: T, id: String, field: String, parse: (String) -> T?): T {
        val value = raw.trim()
        if (value.isEmpty()) return fallback
        parse(value)?.let { return it }
        AndroidAgentLogger.warnThrottled("preset_asset_meta_invalid") {
            "Preset meta unrecognized: id=$id field=$field value=$value fallback=$fallback"
        }
        return fallback
    }

    /** 已绑定的 Application Context；没绑过返回 null，由调用方决定怎么留痕。 */
    private fun boundContext(): Context? = AppStrings.contextOrNull

    private fun unknownId(id: String): IllegalArgumentException =
        IllegalArgumentException("unknown builtin preset id: $id")
}
