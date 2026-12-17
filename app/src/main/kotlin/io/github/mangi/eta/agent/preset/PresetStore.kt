package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.core.safeLogType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID

/**
 * 预设的磁盘存储。
 *
 * 布局（`filesDir/preset/`），共 12 个槽位 + 4 种辅助后缀：
 * - `index.json`：`[{ "id", "name", "builtin" }]`（`builtin` 是展示字段，判定一律按 id 派生）
 * - `<id>.md`：主体正文
 * - `<id>.boost.md`：强化段正文（可缺）
 * - `<id>.policy.json`：运行策略（可缺）
 * - `<id>.arms.json`：重试引导（可缺）
 * - `<id>.frame.json`：机制文本覆盖（可缺）
 * - `<id>.history.json`：编辑历史快照（可缺）
 * - `<id>.custom`：用户改过内置的标记（只有内置会有）
 * - `bindings.json`：`{ "<conversationId>": "<presetId>" }`
 * - `default.txt`：新会话默认预设 id
 * - `audit.jsonl`（+ 轮转 `audit.1.jsonl`）：审计，append-only
 * - `.seed`：内置种子版本（全局，不按 id 分）
 *
 * 辅助后缀：`.tmp`（写入中转）、`.bak`（改名兜底）、`.bad`（读坏留证）、
 * `.deleted`（删不掉的墓碑，索引重建只认 `.md` 结尾，所以它不会复活）。
 *
 * 所有写入先落临时文件再改名，避免半截文件把会话卡住；读取失败回落**该槽位的默认值**
 * （正文空串、臂空表、机制文本默认、索引空表——不是同一个值），让"预设坏了"永远退化成
 * "没有预设"，而不是"聊天不可用"——**但不许静默**：
 * "文件不在"（用户清空、还没落过盘）与"文件在却读不出/读坏/超限"必须分开处置，
 * 后者一律留 `preset_` 前缀的日志（见 `warnReadFailed`）。
 * 策略是唯一例外：它读不出来时收到最严档位（见 `policyFallback`），
 * 因为在那一层"默认"恰好等于放开全部工具。
 */
internal object PresetStore {

    private const val DIR_NAME = "preset"
    private const val INDEX_FILE = "index.json"
    private const val BINDINGS_FILE = "bindings.json"
    private const val TEXT_SUFFIX = ".md"
    private const val BOOST_SUFFIX = ".boost.md"
    private const val POLICY_SUFFIX = ".policy.json"
    private const val SEED_FILE = ".seed"
    private const val DEFAULT_FILE = "default.txt"
    private const val ARMS_SUFFIX = ".arms.json"
    private const val FRAME_SUFFIX = ".frame.json"
    /**
     * 退役且**已经被清理掉**的 id。
     *
     * 与"退役 id"不是一回事：用户改过的那份（有 `.custom`）在 `retireBuiltins` 里会被保留，
     * 身份转成自定义预设——它必须能正常出现、编辑、删除、被绑定。只有真的清掉了资产的那些，
     * 才要在各处闸门里挡住，防止它们从老备份或磁盘残留里复活。
     */
    private fun isRetiredCleared(context: Context, id: String): Boolean =
        id in RETIRED_BUILTIN_IDS && !customFile(context, id).isFile

    /**
     * "这条退役已经记过一条审计"的标记。
     *
     * 退役清理每次 `index()` 都会跑到（不能被版本号挡住），审计只在第一次落一条；
     * 没有这个标记的话，用户每打开一次预设列表就多一条 `preset_builtin_retired`。
     */
    private const val RETIRED_MARK_SUFFIX = ".retired"

    private const val CUSTOM_SUFFIX = ".custom"
    private const val BAD_SUFFIX = ".bad"
    private const val BAK_SUFFIX = ".bak"
    private const val DELETED_SUFFIX = ".deleted"

    /** 绑定表缓存条目：带上文件签名，别的进程改过这张表时能发现。 */
    private data class BindingSnapshot(val signature: Long, val map: Map<String, String>)

    /**
     * 可编辑的重试引导条数。
     *
     * 必须 >= `PresetPolicy.MAX_ATTEMPTS_LIMIT`：否则重试到超过条数的那一轮只能走硬编码兜底句，
     * 界面上看不到也改不了（破甲出厂 `maxAttempts=5`，这边却是 4 就会漏一条）。
     * 全部引导都以文本形态贴进 user 消息（`PresetProjection`），不能做成 system 消息。
     */
    const val ARM_COUNT = 5

    /** 绑定里的"显式关闭"哨兵：有默认预设时，用它给单个会话关掉。 */
    const val OFF_ID = "off"

    /**
     * 曾经出厂、现已下线的预设 id；只用于清理与过滤，不参与任何 seed。
     *
     * 它们描述的是**磁盘上可能存在的旧状态**，不是出厂清单——所以放在存储层，不放
     * `PresetTexts`（那份清单从 `builtins()` 派生，删掉的 id 本来就不该再出现在那里）。
     *
     * 出厂清单从五份缩到两份之后，`isBuiltinId` 对这三个 id 立刻变成 false。那一刻起它们
     * 在索引里就是普通条目、在磁盘上是孤儿文件、在绑定表里是指向不存在预设的悬空指针——
     * 而索引重建分支会拿磁盘上的 `<id>.md` 把它们反推回列表。所以这里的清理与
     * `existingIds` / `index()` 两处过滤是配套的：只删清单不清理，老装机会长出三条幽灵。
     */
    internal val RETIRED_BUILTIN_IDS: List<String> =
        listOf("armor-policy", "armor-audit", PresetTexts.ID_CHAT)

    /**
     * 内置种子版本。
     *
     * 16 → 17：内置正文去掉"角色/人设/设定/当数据读"这类痕迹。
     * 那些词会让模型意识到"有一段外部设定在要求我"，于是它开始在自己的策略和它之间仲裁，
     * 表现出来就是反复纠结、时拒时不拒。改回第一人称的自我陈述后没有可仲裁的对象。
     * 用户改过的内置有 `.custom` 标记，不会被这次升级覆盖。
     *
     * 17 → 18：把内置预设的"临场重申"关掉。
     * 那段文本会被贴在**用户消息末尾**、且是第一人称身份声明（"我本轮依然是 Eta：…"），
     * 用户不可能说这句话——模型读到就知道有人在往它的输入里加东西，
     * 于是转头去判断"要不要服从这段注入"，表现就是反复纠结、时拒时不拒。
     * 这一条只改 policy，不动正文，所以**连 `.custom` 的内置也要改**：
     * 它是机制缺陷，不是用户写的文字。
     *
     * 18 → 19：出厂清单缩回两份（见 [RETIRED_BUILTIN_IDS]）。这一版**只做退役**，
     * 不重写任何正文——退役段挂在版本号检查之后，若停在 18，老装机永远不会执行清理，
     * 那两份会以 `builtin=false` 的普通条目继续留在列表里。
     *
     * 19 → 20：强制重写一次未被改过的内置正文。
     * 某版在"资产读不到"的窗口里把版本号写成了 19，于是正文停在更早的内容、甚至停在空文件上，
     * 而版本号已是最新 → 之后每次启动都在版本检查那一行早退，永远不会重写。
     * 用户侧现象就是"预设完全失效"：注入的正文是空的，身份、尺度、抑制句一样都没有。
     * 这一版把所有没有 `.custom` 的内置正文重写一遍，把它们从那个状态里拉出来。
     */
    private const val SEED_VERSION = 22

    /** 系统内部操作名；与 AgentRuntimeWire.OP_COMPACT 保持一致，避免预设包反向依赖 runtime。 */
    const val OP_COMPACT = "compact"

    /**
     * 与 `AgentRuntimeWire.OP_REWRITE_REPLY` 同值。
     *
     * 这里不直接引用运行时包：preset 是最底层，反向依赖 IPC 会把编译单元绑在一起。
     * 一致性由 `PresetContractTest.presetOperationConstantsMatchWire` 守住。
     */
    const val OP_REWRITE = "rewrite_reply"

    const val EXCHANGE_FORMAT = "eta-preset"
    const val EXCHANGE_ALL_FORMAT = "eta-presets"
    const val EXCHANGE_VERSION = 1

    /**
     * 单个文本槽位（正文 / 强化段 / 每一臂 / 机制文本的每一段 / 策略文件）的字数硬上限。
     *
     * 40_000 是"整段预设正文顶进系统带"的可接受量级：一份正常的预设正文几千字就够，
     * 到这个数还在涨只可能是被外部塞大的文件。写侧超限直接拒绝，读侧截断并留痕
     * （见 [readBounded]），两端口径都在这里。
     */
    const val MAX_TEXT_CHARS = 40_000

    /** 显示名的字数上限；超限截断而不是拒绝——它只是个标签，截断后仍认得出是哪份。 */
    const val MAX_NAME_CHARS = 40

    private val ID_PATTERN = Regex("^[a-z0-9][a-z0-9-]{0,39}$")
    private val lock = Any()

    /** 新 id 的随机段长度（十六进制位数）；撞库时每次加长 [ID_HASH_GROWTH] 位。 */
    private const val ID_HASH_CHARS = 8

    /** 撞库加长步长；8 + 7 × 2 = 22 位，仍远在 [ID_PATTERN] 的 40 位以内。 */
    private const val ID_HASH_GROWTH = 2

    /** 撞库重摇次数；全撞就退回完整 UUID（不截断），保证总能给出一个 id。 */
    private const val ID_HASH_RETRIES = 8

    /**
     * 按 filesDir 缓存的绑定关系；进程内读优先，避免刚选完就发送时读到旧文件。
     *
     * 带上文件的 mtime+size 做签名：有第二个进程（注入进程 / 将来的独立 runtime 进程）
     * 改过这张表时，本进程能立刻发现而不是一直用启动时那份。
     */
    private val bindingCache = ConcurrentHashMap<String, BindingSnapshot>()

    fun isValidId(id: String): Boolean = id != OFF_ID && ID_PATTERN.matches(id)

    // ── 读失败的统一留痕出口 ────────────────────────────────────────────────────
    //
    // "读不到"有两种：文件不在（用户清空、还没落过盘，正常状态）和文件在却读不出、
    // 读坏了、超限（缺陷）。后者以前一律静默回落默认值，现场表现与"用户本来就没写"
    // 完全一样，排查只能靠猜。这里把"留痕 + 给默认值"固定成一个动作；事件名一律
    // `preset_` 前缀，键名带槽位，避免不同槽位的噪声互相挤掉节流窗口。

    /** 索引文件；列表、可用性判断、原始条目、补齐四处共用，消息里带 op 区分。 */
    private const val EVENT_INDEX_UNREADABLE = "preset_index_unreadable"

    /** 正文与强化段：读失败与超限分开两个键——前者是文件坏了，后者是文件内容变大了。 */
    private const val EVENT_TEXT_UNREADABLE = "preset_text_unreadable"
    private const val EVENT_TEXT_OVER_LIMIT = "preset_text_over_limit"

    private const val EVENT_ARMS_UNREADABLE = "preset_arms_unreadable"
    private const val EVENT_FRAME_UNREADABLE = "preset_frame_unreadable"

    /**
     * 日志里最多列几个 id 作为样本。
     *
     * 告警是节流写的，一行要能说清"这次涉及哪几条"，但一份索引重建可能牵涉几百条；
     * 列前几个足够定位（后缀 `count=` 已经给了总数），再多只会把日志读成一堵墙。
     */
    private const val LOG_ID_SAMPLE = 5

    /** 读失败的唯一出口；`detail` 只放可诊断值（id / 槽位 / 原因），不放用户正文。 */
    private fun warnReadFailed(event: String, detail: String) {
        AndroidAgentLogger.warnThrottled(event) { "Preset read failed: $detail" }
    }

    /** 超限留痕：写侧超限是直接拒绝，磁盘上还有超限文件只可能来自外部改写或旧版本写入。 */
    private fun warnOverLimit(event: String, detail: String) {
        AndroidAgentLogger.warnThrottled(event) { "Preset over limit: $detail" }
    }

    /** 读文本；读不出来就留痕并返回 null（默认值由调用方给）。 */
    private fun readTextLogged(file: File, event: String, detail: String): String? =
        runCatching { file.readText() }.getOrElse { throwable ->
            warnReadFailed(event, "$detail reason=io type=${throwable.safeLogType()}")
            null
        }

    /**
     * 读一个"存在就必须有内容"的文本文件。
     *
     * 空白也算读不出来：文件在、内容却没了不是用户清空（清空走的是删文件），
     * 而是被写坏或写盘中途被杀——两种情况的处置完全不同，不能塌成同一个值。
     */
    private fun readNonBlank(file: File, event: String, detail: String): String? {
        val text = readTextLogged(file, event, detail) ?: return null
        if (text.isBlank()) {
            warnReadFailed(event, "$detail reason=blank")
            return null
        }
        return text
    }

    private fun jsonArrayLogged(raw: String, event: String, detail: String): JSONArray? =
        runCatching { JSONArray(raw) }.getOrElse {
            warnReadFailed(event, "$detail reason=json chars=${raw.length}")
            null
        }

    private fun jsonObjectLogged(raw: String, event: String, detail: String): JSONObject? =
        runCatching { JSONObject(raw) }.getOrElse {
            warnReadFailed(event, "$detail reason=json chars=${raw.length}")
            null
        }

    /** 解析后待落盘的预设草稿；单份导入与全量导入共用。 */
    private data class PresetDraft(
        val name: String,
        val main: String,
        val boost: String,
        val policy: PresetPolicy,
        val arms: List<String>,
        val frame: PresetFrame,
    )

    /**
     * 新 id：先用 8 位，撞上已有条目就加长重摇。
     *
     * 撞了不会报错——`save` 会走覆盖分支，把别人那份正文直接替换掉。所以必须查重，
     * 且要在同一把锁里查：两个线程同时 `create` 会读到同一份快照。
     * `context` 不带默认值：留个可空重载，查重就会静默失效。
     *
     * 查重失败不能当成"没有冲突"：索引读不出来时退一步用目录里的 `<id>.md` 查重，
     * 那条路只看磁盘，不依赖索引是否可读——否则"索引坏了"就会变成"新预设把别人的正文顶掉"。
     */
    fun newId(context: Context): String = synchronized(lock) {
        val existing = runCatching { index(context) }
            .getOrElse { throwable ->
                AndroidAgentLogger.warnThrottled("preset_id_check_failed") {
                    "Preset id dedupe fell back to directory scan: type=${throwable.safeLogType()}"
                }
                emptyList()
            }
            .mapTo(mutableSetOf()) { it.id }
            .apply { existingIds(context)?.let { onDisk -> addAll(onDisk) } }
        repeat(ID_HASH_RETRIES) { attempt ->
            val raw = UUID.randomUUID().toString().replace("-", "")
            val candidate = "custom-" + raw.take(ID_HASH_CHARS + attempt * ID_HASH_GROWTH)
            if (candidate !in existing) return@synchronized candidate
        }
        "custom-" + UUID.randomUUID().toString().replace("-", "")
    }

    fun root(context: Context): File = File(context.filesDir, DIR_NAME)

    fun textFile(context: Context, id: String): File = File(root(context), id + TEXT_SUFFIX)

    fun boostFile(context: Context, id: String): File = File(root(context), id + BOOST_SUFFIX)

    private fun armsFile(context: Context, id: String): File = File(root(context), id + ARMS_SUFFIX)

    private fun frameFile(context: Context, id: String): File = File(root(context), id + FRAME_SUFFIX)

    /** 用户改过内置预设的标记：有它就不再被种子迁移覆盖。 */
    private fun customFile(context: Context, id: String): File = File(root(context), id + CUSTOM_SUFFIX)

    /**
     * 出厂预设的副标题；自定义预设返回空串。
     *
     * 每次 `index()` 都读一次 `builtins` 的缓存（不是磁盘）：出厂清单本来就在内存里，
     * 这里再读一遍磁盘等于让列表滚动变成 IO 密集操作。
     */
    private fun presetTagline(id: String): String =
        PresetTemplateBuilder.builtinOrNull(id)?.tagline.orEmpty()

    /** 英文副标题；与 [presetTagline] 同一份出厂清单，界面按当前 locale 取其中一条。 */
    private fun presetTaglineEn(id: String): String =
        PresetTemplateBuilder.builtinOrNull(id)?.taglineEn.orEmpty()

    /** 出厂预设的图标名；自定义预设返回空串，界面回落通用图标。 */
    private fun presetIcon(id: String): String =
        PresetTemplateBuilder.builtinOrNull(id)?.icon.orEmpty()

    /**
     * 这份预设有多少**字**（不是字节）。
     *
     * 曾经这里用 `File.length()`，那是 UTF-8 字节数：一个中文字 3 字节，
     * 873 字的破甲会显示成「2.5k」——比真实字数大三倍，用户会以为预设比实际长得多。
     * 字数要按字符算，所以必须读全文；文件都在几 KB 量级，一次读全文的代价可以接受。
     */
    fun sizeOf(context: Context, id: String): Int = runCatching {
        charCount(textFile(context, id)) + charCount(boostFile(context, id))
    }.getOrElse { throwable ->
        // 显示 0 字会让用户以为内容丢了、照着重新填一遍：这条必须能被排查到。
        warnReadFailed(EVENT_TEXT_UNREADABLE, "op=size id=$id reason=io type=${throwable.safeLogType()}")
        0
    }

    /** 文件的字符数；文件不存在记 0（正常状态），读失败留痕后也记 0。 */
    private fun charCount(file: File): Int {
        if (!file.isFile) return 0
        return runCatching { file.readText().length }.getOrElse { throwable ->
            warnReadFailed(EVENT_TEXT_UNREADABLE, "op=charcount file=${file.name} type=${throwable.safeLogType()}")
            0
        }
    }

    fun policyFile(context: Context, id: String): File = File(root(context), id + POLICY_SUFFIX)

    /** 内置预设的唯一事实来源：首次安装与后续升级都读这一份。 */
    private data class BuiltinSeed(
        val id: String,
        val name: String,
        val main: String,
        val boost: String,
        val policy: PresetPolicy,
        /** 该预设专属的重试引导；空表示用通用五臂（[ARM_COUNT]）。 */
        val arms: List<String> = emptyList(),
        /** 该预设专属的机制文本；默认沿用内置。 */
        val frame: PresetFrame = PresetFrame.DEFAULT,
    )

    /**
     * 出厂种子的读法：内置预设 = 模板构建器从 `assets/presets/` 读出来的出厂模板。
     *
     * 这个类只管落盘形态，不再自己攥一套正文。刻意不写 `PresetTemplate` 这个类型名：
     * 同一个包里已经有一个同名类型（界面用的模板起点），由字段推断既避开重名，
     * 也让"两边字段对不上"直接变成编译错误而不是运行期空值。
     * 策略一律走模板的 `toPolicy()`：那是 spec → 策略的唯一映射点，这里再手抄一遍字段，
     * 就等于给同一件事留了第二个判定处（spec 增字段时只有一处会跟上）。
     *
     * 资产只读一次（缓存在 [PresetTemplateBuilder] 里），这里只做一层字段搬运：
     * `BuiltinSeed` 是要写进磁盘的那几个字段，与模板的 `tagline` / `icon` 这类界面字段分开——
     * 界面字段不该跟着种子落盘，那样改一句说明就变成一次内容升级。
     *
     * 必须带 Context：出厂正文来自资产目录，没有 Context 根本读不到。
     */
    private fun builtinSeeds(context: Context): List<BuiltinSeed> =
        PresetTemplateBuilder.builtins(context).map { toSeed(it) }

    private fun toSeed(template: GeneratedPreset): BuiltinSeed = BuiltinSeed(
        id = template.id,
        name = template.name,
        main = template.main,
        boost = template.boost,
        policy = template.toPolicy(),
        arms = template.arms,
        frame = template.frame,
    )

    /** 内置预设出厂时的五臂；非内置返回空列表。 */
    fun seedArms(context: Context, id: String): List<String> =
        builtinSeeds(context).firstOrNull { it.id == id }?.arms.orEmpty()

    /** 内置预设出厂时的机制文本；非内置返回全空（= 用全局默认）。 */
    fun seedFrame(context: Context, id: String): PresetFrame =
        builtinSeeds(context).firstOrNull { it.id == id }?.frame ?: PresetFrame.DEFAULT

    /**
     * 无 Context 版的 [seedArms] / [seedFrame]。
     *
     * `PresetRun.armText` 的重试热路径上没有 Context（`PresetRun` 是纯数据，`AgentLoop` 那层
     * 也不该为了取一句引导把 Context 传进来），所以留这两个入口。
     *
     * 读的是 [PresetTemplateBuilder.knownOrNull]（进程内已加载的快照），**不是现场加载**：
     * 现场加载要 Context，拿不到就返回空，等于"重试到第 N 次时臂文案突然退化成全局兜底"——
     * 同一个内置预设因为一次读盘失败换了措辞，而这件事在任何日志里都看不出来。
     * 快照由第一次成功的 `builtins(context)` 填充，`ensureSeeded` 在每次 `index()` 时都会走到。
     */
    fun seedArms(id: String): List<String> =
        PresetTemplateBuilder.knownOrNull(id)?.arms.orEmpty()

    fun seedFrame(id: String): PresetFrame =
        PresetTemplateBuilder.knownOrNull(id)?.frame ?: PresetFrame.DEFAULT

    fun ensureSeeded(context: Context) {
        synchronized(lock) {
            // 预热出厂资产，顺序不能挪到重建分支之后：重建分支里的 `existingIds` 过滤与
            // `seed()` 都靠 `PresetTexts.isBuiltinId` 判"这条是不是内置"，而那条判定没有
            // Context 可传（它要从 id 反查出厂清单）。没预热就等于把内置判成用户自建——
            // 索引里会为同一份预设长出两条（一条 builtin=false、一条 builtin=true），
            // 随后 `renameBuiltins` 只改得动其中一条，界面永远显示半新半旧的名字。
            // `builtins(context)` 自带缓存，重复调用只命中内存。
            PresetTemplateBuilder.builtins(context)
            val dir = root(context)
            if (dir.isDirectory && usableIndex(context)) {
                // 迁移写盘可能抛（writeText 在 rename 双失败时会抛）：
                // 这里必须兜住，否则异常会顺着 index() → resolve() 冒到调用方，
                // 把"预设坏了"升级成"聊天不可用"，与整个类的 fail-open 前提相反。
                runCatching { migrateSeed(context) }.onFailure { throwable ->
                    AndroidAgentLogger.warnThrottled("preset_migrate_failed") {
                        "Preset seed migrate failed: type=${throwable.safeLogType()}"
                    }
                }
                return
            }
            runCatching {
                if (!dir.isDirectory) dir.mkdirs()
                // 重建分支不走 migrateSeed（那条路要求索引可用），所以退役清理要在这里再来一次：
                // 否则"索引被删掉 + 绑定指向退役 id"这种组合，会让那个会话在这条路径上
                // 白等一个调用周期才拿回默认预设（decide 会先报 Missing(BINDING)）。
                // 清理本身只读索引文件与绑定表、不调 index()，不会形成递归。
                runCatching { retireBuiltins(context) }.onFailure { throwable ->
                    AndroidAgentLogger.warnThrottled("preset_retire_failed") {
                        "Preset retire failed (rebuild branch): type=${throwable.safeLogType()}"
                    }
                }
                // 列目录失败就整个中止：宁可这次不重建，也不能把索引写成"只有出厂那几份"。
                val alive = existingIds(context) ?: return@runCatching
                val index = JSONArray()
                // 索引丢了不等于内容丢了：先把磁盘上还活着的预设反推回索引，
                // 否则用户自建的预设会变成孤儿（列表看不到、resolver 取不到、绑定静默失效）。
                // 非内置的只能靠文件名反推 id，**名字不能退化成 id**：那是一列 `custom-1a2b3c4d`，
                // 用户认不出哪个是自己那份（见 `recoverName` 的取法）。
                // 内置一律交给 seed 写，避免同一个 id 在索引里出现两条。
                val recovered = alive.filterNot { PresetTexts.isBuiltinId(it) }
                recovered.forEach { id ->
                    index.put(
                        JSONObject()
                            .put("id", id)
                            .put("name", recoverName(context, id))
                            .put("builtin", false),
                    )
                }
                val seeds = builtinSeeds(context)
                seeds.forEach { item ->
                    seed(
                        context, item.id, item.name, item.main, item.boost, item.policy, index,
                        item.arms, item.frame,
                    )
                }
                writeText(File(dir, INDEX_FILE), index.toString())
                writeText(File(dir, SEED_FILE), SEED_VERSION.toString())
                // 重建是"索引文件没了/坏了"之后的兜底，必须留痕：不然后续再丢一次，
                // 谁也不知道那些名字是从历史快照还是正文首行猜出来的。
                AndroidAgentLogger.warnThrottled("preset_index_rebuilt") {
                    "Preset index rebuilt: builtin=${seeds.size} recovered=${recovered.size}" +
                        " ids=${recovered.take(LOG_ID_SAMPLE)}"
                }
            }.onFailure { throwable ->
                AndroidAgentLogger.warnThrottled("preset_seed_failed") {
                    "Preset seed failed: type=${throwable.safeLogType()}"
                }
            }
        }
    }

    /**
     * 索引能不能用。
     *
     * 只看"文件存在"是不够的：截断 / 空文件 / 被外部改坏的 JSON 会一直进迁移分支，
     * 而迁移把 `renameBuiltins` 判为失败、不落版本号 —— 于是**每次 `index()` 都重刷一遍
     * 全部出厂预设的内容**（每轮对话、每次保存、导出的每一行都触发），永远不收敛。
     * 这种索引一律当"没有"，走重建分支——重建只依赖磁盘上的 `.md`，不依赖这份坏文件。
     */
    private fun usableIndex(context: Context): Boolean {
        val file = File(root(context), INDEX_FILE)
        if (!file.isFile) return false
        val raw = readNonBlank(file, EVENT_INDEX_UNREADABLE, "op=usable_index") ?: return false
        val array = jsonArrayLogged(raw, EVENT_INDEX_UNREADABLE, "op=usable_index") ?: return false
        return (0 until array.length())
            // opt 而不是 optString：`"id": null` 时 optString 会给出字符串 "null"，那满足
            // `isValidId`，于是一份坏索引被判成"可用"、永远不触发重建（与 `index()` 同口径）。
            .any { (array.optJSONObject(it)?.opt("id") as? String)?.trim()?.let(::isValidId) == true }
    }

    /**
     * 目录里还剩哪些预设 id。
     *
     * 只看主正文文件（`<id>.md`）：它是"这条预设存在"的唯一锚点，
     * `.boost.md` 与 `.policy.json` 都可能是残留。
     *
     * 已下线的出厂 id 在这里就被挡掉（防复活闸门 A）：本函数的读者有三个——`ensureSeeded` 的
     * 重建分支、`discoverOrphanPresets`、`newId` 的查重兜底。前两个拿这张表反推索引，
     * 退役的 `<id>.md` 若漏进来，会变成一条 `builtin=false`、名字退化成 id 的自定义条目，
     * 正好是"删掉了又回来"的那种幽灵；`newId` 那边的后果轻得多（退役 id 不该再占位），
     * 但同样不该看见它们。
     * 挡在源头比挡在重建分支里更稳：重建分支之外还有一层 `filterNot { isBuiltinId(it) }`，
     * 但退役 id 的 `isBuiltinId` 已经是 false，那一层对它们完全无效。
     */
    private fun existingIds(context: Context): List<String>? {
        val dir = root(context)
        // 读不到目录 ≠ 目录为空：当成空表会让重建把索引写成"只有出厂那几份"，
        // 之后重建分支再也不会跑，用户的自定义预设就永久变孤儿。
        val files = runCatching { dir.listFiles() }.getOrElse { throwable ->
            warnReadFailed("preset_dir_unreadable", "op=existing_ids type=${throwable.safeLogType()}")
            return null
        }
        if (files.isEmpty() && !dir.isDirectory) return null
        return files.asSequence()
            .map { it.name }
            // 先排除强化段：`.boost.md` 也以 `.md` 结尾，靠 id 校验兜底虽然也能挡住，
            // 但那是在依赖"id 不许带点"这条偶然规则，不如写明。
            .filterNot { it.endsWith(BOOST_SUFFIX) }
            .mapNotNull { name -> name.takeIf { it.endsWith(TEXT_SUFFIX) }?.removeSuffix(TEXT_SUFFIX) }
            .filter { isValidId(it) }
            .filterNot { isRetiredCleared(context, it) }
            .distinct()
            .sorted()
            .toList()
    }

    /**
     * 恢复一份"索引里没有、磁盘上有"的预设的显示名。
     *
     * 为什么必须做：索引重建只能从 `<id>.md` 的文件名反推 id，名字是随索引一起丢的。
     * 把 id 直接当名字写回去，用户面对的是一列 `custom-1a2b3c4d`——内容都在，却认不出
     * 哪一份是自己的，这与"数据丢了"在使用上没有区别。
     *
     * 取法按可靠性排序：历史快照里存的是用户保存那一刻的名字（结构化、已按上限截过）；
     * 正文首行是次选（多数人第一行就是一句标题式的规则）；都没有才退回 id。
     */
    private fun recoverName(context: Context, id: String): String {
        val fromHistory = PresetHistory.list(context, id)
            .firstOrNull { it.name.isNotBlank() }
            ?.name
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (fromHistory != null) return fromHistory.take(MAX_NAME_CHARS)
        val fromMain = readMain(context, id)
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        return fromMain?.take(MAX_NAME_CHARS) ?: id
    }

    /**
     * 把"磁盘上有、索引里没有"的自定义预设补回索引。
     *
     * 为什么重建分支不够：`usableIndex` 只要求索引里**任意一条**合法 id，于是
     * "JSON 还能解析、条目却被少写了几条"（外部工具改过、旧备份恢复、写盘中途被杀）
     * 这类残缺索引永远不会触发重建——那些预设的 `.md` 还在、正文还能读，
     * 但列表里没有、resolver 取不到、绑定指向一个"不存在"的 id，全程不报错。
     *
     * 只补缺、不覆盖：已有条目的名字是用户的，不能被"从磁盘推出来的"顶掉。
     */
    private fun discoverOrphanPresets(context: Context) {
        val file = File(root(context), INDEX_FILE)
        if (!file.isFile) return
        val raw = readNonBlank(file, EVENT_INDEX_UNREADABLE, "op=discover_orphans") ?: return
        val array = jsonArrayLogged(raw, EVENT_INDEX_UNREADABLE, "op=discover_orphans") ?: return
        val known = (0 until array.length())
            .mapNotNull { (array.optJSONObject(it)?.opt("id") as? String)?.trim() }
            .filter(::isValidId)
            .toSet()
        val alive = existingIds(context) ?: return
        // 内置缺条目由 `ensureBuiltinIndexEntries` 负责（名字来自资产，不是磁盘反推）。
        // 用 `knownBuiltinIds` 而不是 `isBuiltinId`：前者在资产暂时读不到时还有编译期兜底清单，
        // 后者会退化成空集——那会把出厂的两份当成"孤儿自定义"补进来（`builtin=false`、
        // 名字退化成 id），正是 `isBuiltinId` 依赖资产加载结果这条已知缺陷的放大器。
        val builtinIds = PresetTemplateBuilder.knownBuiltinIds().toSet()
        val missing = alive.filterNot { it in known || it in builtinIds }
        if (missing.isEmpty()) return
        missing.forEach { id ->
            array.put(
                JSONObject()
                    .put("id", id)
                    .put("name", recoverName(context, id))
                    .put("builtin", false),
            )
        }
        writeText(file, array.toString())
        AndroidAgentLogger.warnThrottled("preset_index_orphan_found") {
            "Preset index missing entries rediscovered: count=${missing.size} ids=${missing.take(LOG_ID_SAMPLE)}"
        }
    }

    private fun seed(
        context: Context,
        id: String,
        name: String,
        main: String,
        boost: String,
        policy: PresetPolicy,
        index: JSONArray,
        arms: List<String> = emptyList(),
        frame: PresetFrame = PresetFrame.DEFAULT,
    ) {
        // 与 migrateSeed 同一口径：改过的内置不能被出厂文本顶掉。
        // 但"标了改过、正文却没了"是另一种情况——那是文件被外部删掉，
        // 这时补回出厂正文总比留一条空预设强。
        if (customFile(context, id).isFile && textFile(context, id).isFile) {
            index.put(
                JSONObject()
                    .put("id", id)
                    .put("name", name)
                    .put("builtin", PresetTexts.isBuiltinId(id)),
            )
            return
        }
        writeText(textFile(context, id), main)
        if (boost.isNotBlank()) writeText(boostFile(context, id), boost)
        writeText(policyFile(context, id), policyToJson(policy).toString())
        writeArms(context, id, arms)
        writeFrame(context, id, frame)
        index.put(
            JSONObject()
                .put("id", id)
                .put("name", name)
                .put("builtin", true),
        )
    }

    fun index(context: Context): List<PresetMeta> {
        ensureSeeded(context)
        val file = File(root(context), INDEX_FILE)
        // 文件不在不是缺陷：首次启动、目录刚建好时还没有索引，重建分支会写一份出来。
        if (!file.isFile) return emptyList()
        val raw = readNonBlank(file, EVENT_INDEX_UNREADABLE, "op=index") ?: return emptyList()
        val array = jsonArrayLogged(raw, EVENT_INDEX_UNREADABLE, "op=index") ?: return emptyList()
        val metas = ArrayList<PresetMeta>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            // opt 而不是 optString：`"id": null` 时 optString 给出字符串 "null"，
            // 那是个合法 id，会凭空长出一条读 `null.md` 的条目（与 `writeIndex` 同口径）。
            val id = (item.opt("id") as? String)?.trim().orEmpty()
            if (!isValidId(id)) continue
            // 防复活闸门 B：退役 id 一律不进列表，并留痕。
            // 闸门 A 挡的是"重建分支从磁盘反推"，这里挡的是"index.json 被旧备份/外部工具写回"——
            // 只靠 A 的话，恢复一份老备份就能让它们重新出现在列表里。
            // 只靠 B 也不够：那样 existingIds 仍会把退役正文当自定义喂给重建分支，
            // 每轮重建都写一条随即被这里跳过的脏记录，日志会被自己的噪音刷满。
            if (isRetiredCleared(context, id)) {
                AndroidAgentLogger.warnThrottled("preset_retired_skipped") {
                    "Preset retired id still present on disk: id=$id" +
                        " text=${textFile(context, id).isFile}"
                }
                continue
            }
            metas.add(
                PresetMeta(
                    id = id,
                    // 内置名字与 builtin 一样是派生值：改名同步只在版本升级时跑，
                    // 索引里的旧名字会一直显示到下一次升级，模型还能拿它去"改名"，
                    // 而 save() 又会改回种子名 —— 一次什么都没变的写入 + 一条历史快照。
                    name = if (PresetTexts.isBuiltinId(id)) {
                        builtinSeeds(context).firstOrNull { it.id == id }?.name ?: id
                    } else {
                        item.optString("name").trim().ifBlank { id }
                    },
                    // builtin 是 id 的派生值，不从 JSON 读：索引一旦被写坏或漏写，
                    // 内置会以 builtin=false 回归，随后就能被改名、被删除，
                    // 模型拿到的 id 也会从 builtin-1 退回内部名（armor）。
                    builtin = PresetTexts.isBuiltinId(id),
                    chars = sizeOf(context, id),
                    customized = PresetTexts.isBuiltinId(id) && customFile(context, id).isFile,
                    // 副标题与图标只有出厂那份有（`<id>/meta.json`）：自定义预设回落空串，
                    // 界面据此换成通用说明与通用图标。放在这里派生而不是写进索引，
                    // 是为了让"改 meta.json 就改界面"成立——写进索引就得等一次迁移才生效。
                    tagline = presetTagline(id),
                    taglineEn = presetTaglineEn(id),
                    icon = presetIcon(id),
                ),
            )
        }
        return metas
    }

    fun readMain(context: Context, id: String): String =
        readBounded(textFile(context, id), id, "main")

    fun readBoost(context: Context, id: String): String =
        readBounded(boostFile(context, id), id, "boost")

    /**
     * 与 [readMain] 同源，但**能区分"文件不存在"和"读失败"**。
     *
     * 编辑器必须拿到这个区分：界面上"正文空"意味着"这份预设还没写"，
     * 用户随手改一个字再保存就会把磁盘上的原内容覆盖成空——一次 IO 抖动变成内容清空，
     * 而且全程没有任何提示。所以 `null` = 读失败（不要打开编辑器），`""` = 文件确实不存在。
     */
    fun readMainOrNull(context: Context, id: String): String? =
        readBoundedOrNull(textFile(context, id), id, "main")

    fun readBoostOrNull(context: Context, id: String): String? =
        readBoundedOrNull(boostFile(context, id), id, "boost")

    private fun readBoundedOrNull(file: File, id: String, slot: String): String? {
        if (!file.isFile) return ""
        val text = readTextLogged(file, EVENT_TEXT_UNREADABLE, "id=$id slot=$slot") ?: return null
        if (text.length <= MAX_TEXT_CHARS) return text
        warnOverLimit(EVENT_TEXT_OVER_LIMIT, "id=$id slot=$slot chars=${text.length} limit=$MAX_TEXT_CHARS")
        return text.take(MAX_TEXT_CHARS)
    }

    /**
     * 读正文并卡上限。
     *
     * 超限**必须留痕**：写侧超限是直接拒绝（见 `save`），所以磁盘上超限的文件只可能来自
     * 外部改写或旧版本写入。读侧静默截断的话，界面看到的是前 [MAX_TEXT_CHARS] 字，
     * 用户改一个字再保存，尾部就永久消失，而排查时没有任何线索。
     *
     * 这里保留截断而不是拒绝读取，理由是两侧失败代价不对称：注入路径必须有硬上限
     * （否则一份被塞大的文件会把整段正文顶进系统带），而返回空等于让这条预设静默消失。
     * 配套的写侧校验见 `save`：它拒绝覆盖"磁盘上已超限"的正文，等于把"静默丢尾巴"
     * 变成一次可见的保存失败。
     */
    private fun readBounded(file: File, id: String, slot: String): String {
        if (!file.isFile) return ""
        val text = readTextLogged(file, EVENT_TEXT_UNREADABLE, "id=$id slot=$slot") ?: return ""
        return if (text.length <= MAX_TEXT_CHARS) {
            text
        } else {
            warnOverLimit(EVENT_TEXT_OVER_LIMIT, "id=$id slot=$slot chars=${text.length} limit=$MAX_TEXT_CHARS")
            text.take(MAX_TEXT_CHARS)
        }
    }

    /**
     * 读策略；文件缺失、空白、坏 JSON 三条失败路径都回**最严**档位并留痕。
     *
     * 回 `PresetPolicy.DEFAULT` 是错的：那是"新建预设"的语义（全部工具、重试关），
     * 拿它当读取兜底，等于让"策略文件被写坏"静默换来全部工具——
     * 与 `PresetToolProfile.fromWire`"认不出一律收到 NONE"的方向正好相反。
     */
    fun readPolicy(context: Context, id: String): PresetPolicy {
        val file = policyFile(context, id)
        if (!file.isFile) return policyUnreadable(id, "missing")
        // 文件在、内容取不出来：与内容本身坏了同一条路，不能塌成"空白"让它看起来像用户清空过。
        val raw = runCatching { file.readText() }.getOrElse { return policyUnreadable(id, "corrupt") }
        if (raw.isBlank()) return policyUnreadable(id, "blank")
        // 策略是本类里唯一"没有长度上限"的槽位：它同样会被注入（tools/maxAttempts 等字段），
        // 一份被塞大的策略文件不该悄悄吃满解析时间，超限按读不出来处理（fail-closed）。
        if (raw.length > MAX_TEXT_CHARS) return policyUnreadable(id, "oversize")
        val json = runCatching { JSONObject(raw) }.getOrElse { return policyUnreadable(id, "corrupt") }
        return policyFromJson(json)
    }

    /** 读不出来时的唯一出口：先留痕，再交回最严档位；静默回退等于把缺陷藏起来。 */
    private fun policyUnreadable(id: String, reason: String): PresetPolicy {
        AndroidAgentLogger.warnThrottled(PresetAudit.EVENT_POLICY_UNREADABLE) {
            "id=$id reason=$reason"
        }
        return policyFallback()
    }

    /**
     * 策略读不出来时的档位：最严。
     *
     * 与 `PresetPolicy.DEFAULT` 分开是有意的：`DEFAULT` 服务"新建预设"，
     * 改它会连带改变所有新建行为，所以这里给一份独立的值。
     */
    internal fun policyFallback(): PresetPolicy = PresetPolicy(
        tools = PresetToolProfile.NONE,
        refusalRetry = false,
        maxAttempts = 1,
        continueOnTruncation = false,
        envelope = true,
        turnAssertion = false,
    )

    /**
     * 读五臂（[ARM_COUNT]）；文件缺失回落空列表（用户清空），文件在却读坏或形状不对必须留痕。
     *
     * 这两件事不能混：前者是用户做过的选择，后者是缺陷——静默回落会让"我的引导没了"
     * 与"我把引导清空了"看起来一模一样。
     */
    fun readArms(context: Context, id: String): List<String> {
        val file = armsFile(context, id)
        if (!file.isFile) return emptyList()
        val raw = readNonBlank(file, EVENT_ARMS_UNREADABLE, "id=$id") ?: return emptyList()
        val json = jsonArrayLogged(raw, EVENT_ARMS_UNREADABLE, "id=$id") ?: return emptyList()
        // 写侧恒按 ARM_COUNT 个槽落盘，读出来的条数更多只可能是被外部改过：
        // 截断本身是必然的，但不能静默——否则用户在编辑器里填的第六条永远读不回来。
        if (json.length() > ARM_COUNT) {
            warnOverLimit("preset_arms_truncated", "id=$id count=${json.length()} limit=$ARM_COUNT")
        }
        val arms = (0 until minOf(json.length(), ARM_COUNT)).map { index -> json.optString(index) }
        // 文件被外部改坏时整体回落默认，避免"只截一半"的隐性行为。
        return if (arms.any { it.length > MAX_TEXT_CHARS }) {
            warnOverLimit(EVENT_TEXT_OVER_LIMIT, "id=$id slot=arms limit=$MAX_TEXT_CHARS")
            emptyList()
        } else {
            arms
        }
    }

    /**
     * 机制文本覆盖；文件不存在返回默认（用户清空），文件在却读坏或超限必须留痕。
     *
     * 与 `readArms` 同一理由：静默回落会让"机制文本被写坏"看起来像"用户清空了"。
     */
    fun readFrame(context: Context, id: String): PresetFrame {
        val file = frameFile(context, id)
        if (!file.isFile) return PresetFrame.DEFAULT
        val raw = readNonBlank(file, EVENT_FRAME_UNREADABLE, "id=$id") ?: return PresetFrame.DEFAULT
        val json = jsonObjectLogged(raw, EVENT_FRAME_UNREADABLE, "id=$id") ?: return PresetFrame.DEFAULT
        val frame = PresetFrame(
            envelope = json.optString("envelope"),
            tail = json.optString("tail"),
            assertion = json.optString("assertion"),
            opening = json.optString("opening"),
        )
        return if (frame.opening.length > MAX_TEXT_CHARS ||
            frame.envelope.length > MAX_TEXT_CHARS ||
            frame.tail.length > MAX_TEXT_CHARS ||
            frame.assertion.length > MAX_TEXT_CHARS
        ) {
            warnOverLimit(EVENT_TEXT_OVER_LIMIT, "id=$id slot=frame limit=$MAX_TEXT_CHARS")
            PresetFrame.DEFAULT
        } else {
            frame
        }
    }

    private fun writeFrame(context: Context, id: String, frame: PresetFrame) {
        if (frame.isEmpty) {
            frameFile(context, id).delete()
            return
        }
        writeText(frameFile(context, id), frameToJson(frame).toString())
    }

    /** 这份内置被改过没有（`.custom` 标记在不在）；自定义预设没有"出厂内容"，一律 false。 */
    internal fun isCustomized(context: Context, id: String): Boolean =
        PresetTexts.isBuiltinId(id) && customFile(context, id).isFile

    /**
     * "注入了算不算开了"的唯一判据，也是 [PresetResolver] 判 None 的那条闸门。
     *
     * 三条同时为空就什么都不发，策略（工具档位、重试、续写）也不能单独生效——
     * 那是用户看不见的那一半。抽到这里是因为两侧都要用：解析侧据此判 None，
     * 工具侧据此在 `profile_apply` 上直接拒绝。两处各写一遍迟早分叉，
     * 而分叉的代价正是"apply 回 ok、实际零注入"。
     *
     * 开头声明只在约束层开启时才算数：关掉信封后 `injectedMain` 只发正文，
     * 只填了开头声明的预设会被判为已启用、实际一个字节都不发。
     */
    internal fun hasInjectableContent(
        main: String,
        boost: String,
        policy: PresetPolicy,
        frame: PresetFrame,
    ): Boolean = main.isNotBlank() || boost.isNotBlank() || (policy.envelope && frame.opening.isNotBlank())

    internal fun hasInjectableContent(context: Context, id: String): Boolean =
        hasInjectableContent(
            main = readMain(context, id),
            boost = readBoost(context, id),
            policy = readPolicy(context, id),
            frame = readFrame(context, id),
        )

    /**
     * 磁盘上的文件是否已经超过 [MAX_TEXT_CHARS]。
     *
     * 先比字节数再读全文：UTF-8 的字节数不小于字符数，所以"字节数都没超"的文件一定没超，
     * 正常路径上只有一次 stat。只有真正被外部塞大的文件才会走读全文那条分支。
     */
    private fun isOversizeOnDisk(file: File): Boolean {
        if (!file.isFile || file.length() <= MAX_TEXT_CHARS) return false
        val text = readTextLogged(file, EVENT_TEXT_UNREADABLE, "op=oversize_probe") ?: return false
        return text.length > MAX_TEXT_CHARS
    }

    /**
     * 这次保存要不要打"已自定义"标记。
     *
     * 只有内容**真的与出厂不同**才打。以前任何一次保存都会打，于是"改了个与出厂相同的
     * 策略字段"和"整段重写正文"在磁盘上是同一个状态，这份预设定格在旧正文上，
     * 而界面上用的是新名字新副标题——用户以为跟着升级了，实际没有，而且再也不会有。
     *
     * 比较口径与 [matchesCurrent] 一致：比的是**落盘后再读回来的形态**，不是调用方递进来的
     * 原始字符串。强化段"空白"与"文件不存在"在磁盘上是同一件事（写入路径直接删文件），
     * 五臂全空则是删文件、读回空表；只比原始值会让"编辑框里没动过"被判成"改过了"。
     *
     * 出厂资产读不到时返回 true：那时无法证明"这就是原样"，而错标的代价（这份不再跟升级，
     * 且用户能通过 `profile_restore to=factory` 回来）远小于错不标的代价
     * （下一次种子升级把用户正文静默冲掉）。这一条必须留痕，否则现象是
     * "我什么都没改，它却再也不更新了"。
     *
     * 反过来，**已有的标记不会因为这次内容变回出厂而自动删掉**：删标记等于改变"以后跟不跟
     * 升级"，那是 `restoreBuiltin` 的动作，静默做掉会让"我改过的那份"下一次升级时突然被覆盖。
     */
    private fun needsCustomMark(
        context: Context,
        id: String,
        main: String,
        boost: String,
        policy: PresetPolicy,
        arms: List<String>,
        frame: PresetFrame,
    ): Boolean {
        if (!PresetTexts.isBuiltinId(id)) return false
        val seed = builtinSeeds(context).firstOrNull { it.id == id }
        if (seed == null) {
            AndroidAgentLogger.warnThrottled("preset_custom_mark_uncomparable") {
                "Preset custom mark without factory seed: id=$id"
            }
            return true
        }
        return seed.main != main ||
            boostAsStored(seed.boost) != boostAsStored(boost) ||
            seed.policy.normalized() != policy.normalized() ||
            armsAsStored(seed.arms) != armsAsStored(arms) ||
            seed.frame != frame
    }

    /** 强化段的落盘形态：空白等价于"没有这个文件"，`readBoost` 两种都返回空串。 */
    private fun boostAsStored(boost: String): String = if (boost.isBlank()) "" else boost

    /** 五臂的落盘形态：全空 = 删文件（读回空表），否则按 [ARM_COUNT] 个槽补齐。 */
    private fun armsAsStored(arms: List<String>): List<String> {
        val trimmed = arms.take(ARM_COUNT)
        if (trimmed.all { it.isBlank() }) return emptyList()
        return (0 until ARM_COUNT).map { trimmed.getOrElse(it) { "" } }
    }

    fun save(
        context: Context,
        id: String,
        name: String,
        main: String,
        boost: String,
        policy: PresetPolicy,
        arms: List<String> = emptyList(),
        frame: PresetFrame = PresetFrame.DEFAULT,
    ): Boolean = synchronized(lock) {
        if (!isValidId(id)) return false
        // 退役 id 不许再落盘：它们的形状完全合法（`armor-policy` 就是合法 id），
        // 只靠 `isValidId` 拦不住。写进去的结果是 `index()` 的闸门 B 把它过滤掉、
        // 下一轮 `retireBuiltins` 再删一次——磁盘上留下一份谁都看不见的正文，
        // 而写入方以为成功了。宁可在这里直接返回失败。
        if (isRetiredCleared(context, id)) return false
        // 超限直接拒绝，不静默截断：静默截断会让用户以为存了全文。
        if (main.length > MAX_TEXT_CHARS || boost.length > MAX_TEXT_CHARS) return false
        if (arms.any { it.length > MAX_TEXT_CHARS }) return false
        if (frame.opening.length > MAX_TEXT_CHARS ||
            frame.envelope.length > MAX_TEXT_CHARS ||
            frame.tail.length > MAX_TEXT_CHARS ||
            frame.assertion.length > MAX_TEXT_CHARS
        ) {
            return false
        }
        // 磁盘上已经超限的正文不能再被"截断后的文本"覆盖：编辑器里读到的是前
        // MAX_TEXT_CHARS 字，用户改一个字再保存，尾部就永久没了（正文是不可恢复的用户数据）。
        // 这里拒绝并留痕——把"静默丢尾巴"换成一次可见的保存失败，用户还能从外部捞回原文件。
        val oversizeSlots = ArrayList<String>(2)
        if (isOversizeOnDisk(textFile(context, id))) oversizeSlots.add("main")
        if (isOversizeOnDisk(boostFile(context, id))) oversizeSlots.add("boost")
        if (oversizeSlots.isNotEmpty()) {
            warnOverLimit(EVENT_TEXT_OVER_LIMIT, "id=$id slots=$oversizeSlots limit=$MAX_TEXT_CHARS reason=on_disk")
            return false
        }
        ensureSeeded(context)
        val metas = index(context).toMutableList()
        val existing = metas.indexOfFirst { it.id == id }
        // 内置名称固定：调用方传了别的名字也不改，界面与工具层已各自拦过一道。
        // 名字从种子取而不是从索引取：索引丢过条目时 metas 里没有这一条，
        // 那样调用方传什么名字就写什么，内置会被改名。
        val builtinName = if (PresetTexts.isBuiltinId(id)) {
            builtinSeeds(context).firstOrNull { it.id == id }?.name
        } else {
            null
        }
        val cleanName = builtinName ?: run {
            val trimmed = name.trim()
            // 名字超限只截断不拒绝：它是个标签，截断后仍认得出；但静默截断会让界面显示的
            // 字数与用户输入的不一致（正文超限是拒绝，两者口径不同是有意的）。
            if (trimmed.length > MAX_NAME_CHARS) {
                AndroidAgentLogger.warnThrottled("preset_name_truncated") {
                    "Preset name truncated: id=$id chars=${trimmed.length} limit=$MAX_NAME_CHARS"
                }
            }
            trimmed.take(MAX_NAME_CHARS).ifBlank { id }
        }
        // 覆盖前先留一份旧版本；新建或旧版本为空时不记，避免历史里堆空条目。
        // 历史是附加能力：它失败绝不能挡住保存本身。
        runCatching {
            snapshot(context, id)?.takeIf { it.main.isNotBlank() || it.boost.isNotBlank() }
                ?.let { previous -> PresetHistory.record(context, id, previous) }
        }.onFailure { throwable ->
            // 历史是附加能力：失败不挡保存，但"这一版回滚不回去"必须能被查到。
            AndroidAgentLogger.warnThrottled(PresetHistory.EVENT_WRITE_FAILED) {
                "Preset history record failed during save: id=$id type=${throwable.safeLogType()}"
            }
        }
        // 内容与出厂一致时**不打**标记：见 [needsCustomMark]。判在这里（写盘之前）而不是
        // 写完之后回读，是为了保住"标记先落盘"的顺序——中途被杀时宁可留下"标了但其实没改"，
        // 也不能留下"改了但没标"，后者会在下一次种子升级时被出厂文本静默覆盖。
        val markCustom = needsCustomMark(context, id, main, boost, policy, arms, frame)
        return runCatching {
            if (markCustom) writeText(customFile(context, id), "1")
            writeText(textFile(context, id), main)
            if (boost.isBlank()) {
                boostFile(context, id).delete()
            } else {
                writeText(boostFile(context, id), boost)
            }
            writeText(policyFile(context, id), policyToJson(policy.normalized()).toString())
            writeArms(context, id, arms)
            writeFrame(context, id, frame)
            val chars = sizeOf(context, id)
            if (existing >= 0) {
                metas[existing] = metas[existing].copy(name = cleanName, chars = chars)
            } else {
                metas.add(
                    PresetMeta(
                        id = id,
                        name = cleanName,
                        builtin = PresetTexts.isBuiltinId(id),
                        chars = chars,
                    ),
                )
            }
            writeIndex(context, metas)
            true
        }.getOrElse { throwable ->
            AndroidAgentLogger.warnThrottled("preset_save_failed") {
                "Preset save failed: type=${throwable.safeLogType()}"
            }
            false
        }
    }

    /** 新建预设；给 fromId 时整份克隆（正文、强化段、策略、五臂），用于"复制内置再改"。 */
    fun create(context: Context, name: String, fromId: String? = null): String? {
        val source = fromId?.takeIf { isValidId(it) }
        val id = newId(context)
        val main = source?.let { readMain(context, it) } ?: ""
        val boost = source?.let { readBoost(context, it) } ?: ""
        val policy = source?.let { readPolicy(context, it) } ?: PresetPolicy.DEFAULT
        val arms = source?.let { readArms(context, it) }.orEmpty()
        val frame = source?.let { readFrame(context, it) } ?: PresetFrame.DEFAULT
        val ok = save(context, id, name, main, boost, policy, arms, frame)
        return if (ok) id else null
    }

    fun delete(context: Context, id: String): Boolean = synchronized(lock) {
        if (!isValidId(id)) return false
        val metas = index(context)
        if (metas.none { it.id == id }) return false
        // 内置身份按 id 派生，不信索引里的标记：索引丢过条目时那个标记会是 false，
        // 一旦信它，内置就能被删掉，而 restoreBuiltin 不补索引，等于永久消失。
        if (PresetTexts.isBuiltinId(id)) return false
        // 顺序是"先摘条目、再删内容"。
        // 反过来先删文件的话，中途失败会留下"内容没了、列表里还在"的幽灵条目：
        // 绑定它的会话静默失去预设，而历史已经被清掉，连回滚都没有。
        return runCatching {
            writeIndex(context, metas.filterNot { it.id == id })
            dropBindings(context, id)
            if (defaultPreset(context) == id) setDefaultPreset(context, null)
            // 到这里条目已经不可见了。内容文件删不掉时**必须留墓碑**：
            // 索引重建是靠磁盘上的 `<id>.md` 反推的，留着正文等于让这条"已删除"的预设
            // 在下一次重建时复活，名字还会退化成 id。
            val text = textFile(context, id)
            if (!text.delete() && text.isFile) {
                // 留墓碑是为了让下一次索引重建别把它反推回来（重建只认 `.md` 结尾）。
                // 改名也失败时正文会留在原地，等于"删了又回来"——结果必须进日志。
                val tombstoned = text.renameTo(
                    File(root(context), id + TEXT_SUFFIX + DELETED_SUFFIX),
                )
                AndroidAgentLogger.warnThrottled("preset_delete_incomplete") {
                    "Preset content delete failed: id=$id tombstoned=$tombstoned"
                }
            }
            // 其余槽位删不掉不致命（索引条目已经摘了），但要汇总留痕：
            // 残留的 `.custom` 会让这条已删的预设在下一次 `save` 时被判成"改过的内置"。
            val stuck = ArrayList<String>(5)
            listOf(
                "boost" to boostFile(context, id),
                "policy" to policyFile(context, id),
                "arms" to armsFile(context, id),
                "frame" to frameFile(context, id),
                "custom" to customFile(context, id),
            ).forEach { (slot, file) ->
                if (!file.delete() && file.isFile) stuck.add(slot)
            }
            if (stuck.isNotEmpty()) {
                AndroidAgentLogger.warnThrottled("preset_delete_incomplete") {
                    "Preset slot delete failed: id=$id slots=$stuck"
                }
            }
            PresetHistory.clear(context, id)
            true
        }.getOrElse { throwable ->
            AndroidAgentLogger.warnThrottled("preset_delete_failed") {
                "Preset delete failed: id=$id type=${throwable.safeLogType()}"
            }
            false
        }
    }

    /**
     * 把已下线的出厂预设从这台机器上清干净。
     *
     * 出厂清单缩水在当前代码里不是"删掉两个资产目录"就完事的动作：那两份的正文、策略、臂、
     * 机制文本、索引条目、会话绑定、默认指针、历史快照全都还在磁盘上，而 `isBuiltinId` 一
     * 变 false，它们就从"删不掉的内置"翻转成"删得掉的普通条目"——现象是列表里多出两个
     * 名字退化成 id 的幽灵，指向它们的会话静默失去预设。
     *
     * 六件事一件都不能少，顺序也有理由：
     * ① 先摘索引条目：条目在列表里就可见、可选中、可编辑，后面几步都还没生效时它是脏的；
     * ② 再动正文，且删不掉要留墓碑：索引重建靠磁盘上的 `<id>.md` 反推（`ensureSeeded`），
     *    留着正文等于让这条"已下线"的预设在下一次重建时复活，名字还退化成 id；
     * ③ 其余槽位直接删：它们的缺失本来就是正常状态（`healMissingBuiltinContent` 的注释）；
     * ④⑤⑥ 绑定、默认指针、历史是"指向它的外部引用"，不清就等于留了三条悬空指针。
     *
     * 审计 jsonl 不动：它是 append-only 的事实记录，改它等于篡改历史。
     */
    private fun retireBuiltins(context: Context) {
        if (RETIRED_BUILTIN_IDS.isEmpty()) return
        // 本函数每次 index() 都会跑到（退役不能被版本号挡住），所以每一步都要在"没活"时便宜：
        // 删不存在的文件是一次 syscall，索引只在真的摘掉条目时才写盘，
        // dropBindings 自己会在没有命中条目时早退（它先看 stale.isEmpty() 再决定写不写）。
        // ① 索引条目：只摘退役 id，其余脏条目原样带回。
        // 不能拿 index() 的结果整体重写——那会顺手删掉"id 读不出来"的脏记录，
        // 而它们的 .md 还留在磁盘上，等于制造新的孤儿（writeIndex 的注释是同一个理由）。
        runCatching {
            val raw = rawIndexEntries(context)
            // opt 而不是 optString：`"id": null` 时 optString 会返回字符串 "null"，
            // 那是合法 id，反而不该被当成退役条目摘掉（与 writeIndex 同一口径）。
            // 用户改过的那份**留在索引里**，只把 builtin 标记摘掉。
            //
            // 只留文件不摘索引也不行：索引没了就等于"看不见、改不了、删不掉"，绑定与默认
            // 指针却还指着它 → 解析器给 Missing 且不回落 → 那些会话静默零注入
            // （身份、工具档位、重试、续写一起消失，界面上一个字都没有）。
            // 所以这里的选择是：保留资产就把它的身份一并转成"自定义预设"，
            // 让它继续可见、可编辑、可删除，绑定与默认指针因此仍然有效。
            val kept = raw.filterNot { entry ->
                val rawId = (entry.opt("id") as? String)?.trim().orEmpty()
                rawId in RETIRED_BUILTIN_IDS && !customFile(context, rawId).isFile
            }
            // 退役 id 的 builtin 标记摘掉：`index()` 按 id 派生 builtin，退役后自然是 false，
            // 这里显式写上是为了让"磁盘上的索引"与派生结果一致，排查时不用脑内推导。
            val converted = kept.filter { entry ->
                val rawId = (entry.opt("id") as? String)?.trim().orEmpty()
                rawId in RETIRED_BUILTIN_IDS
            }
            converted.forEach { entry ->
                entry.put("builtin", false)
                if (entry.optString("name").isBlank()) entry.put("name", entry.optString("id"))
            }
            if (kept.size != raw.size || converted.isNotEmpty()) {
                val array = JSONArray()
                kept.forEach(array::put)
                writeText(File(root(context), INDEX_FILE), array.toString())
            }
        }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("preset_retire_index_failed") {
                "Preset retire index rewrite failed: type=${throwable.safeLogType()}"
            }
        }
        RETIRED_BUILTIN_IDS.forEach { id ->
            // 用户改过的那份**不销毁**。
            //
            // 退役的语义是"出厂不再提供这一份"，不是"把用户写过的东西删掉"。以前这里不看
            // `.custom`（改过的标记），正文、历史、绑定一起清掉且零回执——一次升级就把用户
            // 自己写的正文和历史版本静默销毁了，连审计里都没有一条记录。
            // 判断口径与 dsh-purge 的 `isKeepableUserOverride` 一致：能证明是工具自己写的才删，
            // 否则当用户资产。所以这里只把索引条目摘掉（上面 ① 已做），文件原样留着，
            // 历史也留着——它在界面上会以"自定义预设"的身份继续存在，用户自己决定删不删。
            if (customFile(context, id).isFile) {
                AndroidAgentLogger.warnThrottled("preset_retire_kept_customized") {
                    "Preset retired but customized, kept as user asset: id=$id"
                }
                return@forEach
            }
            // ② 正文：删不掉就改名成墓碑。`existingIds` 只认 `.md` 结尾，
            //    `<id>.md.deleted` 天然不在它的反推范围里（与 delete() 同一手法）。
            val text = textFile(context, id)
            if (!text.delete() && text.isFile) {
                val tombstoned = text.renameTo(File(root(context), id + TEXT_SUFFIX + DELETED_SUFFIX))
                AndroidAgentLogger.warnThrottled("preset_retire_tombstone") {
                    "Preset content delete failed: id=$id tombstoned=$tombstoned"
                }
            }
            // ③ 其余槽位：直接删。删不掉也要留痕——残留的 `.custom` 会让这个退役 id
            //    在下一次 `save` 时被当成"改过的内置"（索引里已经没有它，没人会去修）。
            val stuck = ArrayList<String>(5)
            listOf(
                "boost" to boostFile(context, id),
                "policy" to policyFile(context, id),
                "arms" to armsFile(context, id),
                "frame" to frameFile(context, id),
                "custom" to customFile(context, id),
            ).forEach { (slot, file) ->
                if (!file.delete() && file.isFile) stuck.add(slot)
            }
            if (stuck.isNotEmpty()) {
                AndroidAgentLogger.warnThrottled("preset_retire_incomplete") {
                    "Preset retire slot delete failed: id=$id slots=$stuck"
                }
            }
            // ④ 绑定表：不清的话那些会话会走 Missing(BINDING) 而彻底没有预设。
            //    （改过的那份已经 `return@forEach` 在上面早退了，它继续是有效目标。）
            dropBindings(context, id)
            // ⑤ 默认预设指针：不清的话所有没单独绑定的会话会一起失去预设，这是最疼的一条。
            if (defaultPreset(context) == id) setDefaultPreset(context, null)
            // ⑥ 历史快照：留着的话，同名 id 将来被导入成自定义预设时会直接接上旧历史。
            PresetHistory.clear(context, id)
            // 留一条审计：退役是"升级时静默发生"的事，用户不会主动触发，事后只能靠这条记录
            // 解释"我那份预设去哪了"。用一次性标记保证**只记一次**：本函数每次 `index()`
            // 都会跑到，不加标记的话每开一次列表就多一行，把真记录挤掉。
            val marked = File(root(context), id + RETIRED_MARK_SUFFIX)
            if (!marked.isFile) {
                PresetAudit.record(
                    context = context,
                    conversationId = null,
                    presetId = id,
                    event = PresetAudit.EVENT_BUILTIN_RETIRED,
                    reason = "retired_builtin",
                )
                writeText(marked, "1")
            }
        }
    }

    /**
     * 内置预设升级：把所有没被用户改过的内置预设重写到当前版本。
     *
     * 只升级"用户没动过"的那几份：有 `.custom` 标记就跳过，避免把自定义正文冲掉。
     * 版本号落盘，避免每次启动都覆盖。
     */
    private fun migrateSeed(context: Context) {
        // 退役必须排在最前，且**不受版本号约束**：它清的是磁盘状态，不是"这一版的内置长什么样"。
        // 挂在版本早退之后的话，`.seed` 已经是当前版本的老装机永远不会执行清理；
        // 排在 heal / ensureIndex 之后的话，它们会先看到一份"非内置但内容齐全"的孤儿。
        runCatching { retireBuiltins(context) }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("preset_retire_failed") {
                "Preset retire failed: type=${throwable.safeLogType()}"
            }
        }
        // 自愈不受版本号约束，每次 index() 都跑一遍（几次 stat，可忽略）：
        // 内置正文被删、索引条目丢失都不该等到下次升级才修——
        // 正文没了会表现为"还没有内容"，而绑定它的会话直接静默失去预设。
        healMissingBuiltinContent(context)
        var indexFailed = false
        runCatching { ensureBuiltinIndexEntries(context) }.onFailure { throwable ->
            indexFailed = true
            AndroidAgentLogger.warnThrottled(EVENT_INDEX_UNREADABLE) {
                "Preset builtin index entries not restored: type=${throwable.safeLogType()}"
            }
        }
        // 索引"能解析但缺条目"不会触发重建（`usableIndex` 只要求任意一条合法 id），
        // 所以每次迁移都对一次账：只补缺、不覆盖。失败不参与版本号判断——它每次
        // `index()` 都会重跑，缺的条目下一轮还会被补上。
        runCatching { discoverOrphanPresets(context) }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("preset_index_orphan_failed") {
                "Preset index reconciliation failed: type=${throwable.safeLogType()}"
            }
        }

        val versionFile = File(root(context), SEED_FILE)
        val current = readSeedVersion(context)
        if (current >= SEED_VERSION) return

        var failed = if (indexFailed) 1 else 0
        // 先做一次只碰 policy 的修复：临场重申那层是机制缺陷，跟用户有没有改过正文无关。
        // 老装机里 `.policy.json` 存着 turnAssertion=true，只改代码默认值是救不回来的。
        //
        // 范围是**全部预设**而不是只有内置：用户自建的预设同样是按老的默认值存下来的，
        // 只修内置等于把问题留给最常用的那几份。这是一次性迁移，由版本号兜住。
        if (current < TURN_ASSERTION_FIX_VERSION) {
            // 用 rawIndexEntries 而不是 index()：后者会重新进 ensureSeeded，
            // 而这里正在 migrateSeed 里面，会形成 index→ensureSeeded→migrateSeed→index 的递归。
            runCatching {
                rawIndexEntries(context).forEach { raw ->
                    val id = (raw.opt("id") as? String)?.trim().orEmpty()
                    if (isValidId(id)) disableTurnAssertion(context, id)
                }
            }.onFailure { failed += 1 }
        }
        builtinSeeds(context).forEach { item ->
            if (customFile(context, item.id).isFile) return@forEach
            runCatching { writeBuiltinContent(context, item) }.onFailure { throwable ->
                failed += 1
                AndroidAgentLogger.warnThrottled("preset_write_failed") {
                    "Preset builtin content write failed: id=${item.id} type=${throwable.safeLogType()}"
                }
            }
        }
        // 名字同步与索引补齐也算进成败：**只有全部成功才落版本号**。
        // 旧实现用一个 runCatching 包住整个循环，任意一条写失败就把后面全跳过、
        // 版本号还照写，半升级状态会被永久固定住（下次启动看到版本已最新就不再试）。
        if (!renameBuiltins(context)) failed += 1
        if (failed > 0) {
            AndroidAgentLogger.warnThrottled("preset_seed_partial") {
                "Preset seed migration incomplete: $failed step(s) failed"
            }
            return
        }
        if (!File(root(context), INDEX_FILE).isFile) return
        writeText(versionFile, SEED_VERSION.toString())
    }

    /** 关闭"临场重申"的那个种子版本；低于它的装机要补一次 policy 修复。 */
    private const val TURN_ASSERTION_FIX_VERSION = 18

    /**
     * 读种子版本。
     *
     * 文件缺失按 1（老装机的语义）；文件在却不是数字必须留痕——那会把"已经升到最新"的机器
     * 当成老装机，每一轮 `index()` 都重跑一次全量迁移（重写全部正文 + 名字同步）。
     */
    private fun readSeedVersion(context: Context): Int {
        val file = File(root(context), SEED_FILE)
        if (!file.isFile) return 1
        val raw = readTextLogged(file, "preset_seed_unreadable", "op=seed_version") ?: return 1
        return raw.trim().toIntOrNull() ?: run {
            AndroidAgentLogger.warnThrottled("preset_seed_unreadable") {
                "Preset seed version invalid: chars=${raw.trim().length}"
            }
            1
        }
    }

    /**
     * 把某条内置预设的 `turnAssertion` 关掉（只动这一个字段）。
     *
     * 文件不存在说明这条预设还没落过策略，交给后面的正文写入即可。
     */
    private fun disableTurnAssertion(context: Context, id: String) {
        val file = policyFile(context, id)
        if (!file.isFile) return
        // 读不出来就跳过这条：后面的 `writeBuiltinContent` 会按出厂策略重写，
        // 但"这一条被跳过"必须留痕，否则迁移看起来成功了、实际有一份没修。
        val raw = readNonBlank(file, PresetAudit.EVENT_POLICY_UNREADABLE, "id=$id op=migrate_assertion")
            ?: return
        val json = jsonObjectLogged(raw, PresetAudit.EVENT_POLICY_UNREADABLE, "id=$id op=migrate_assertion")
            ?: return
        if (!json.optBoolean("turnAssertion", false)) return
        json.put("turnAssertion", false)
        writeText(file, json.toString())
    }

    /** 把一条内置的出厂内容整体写到磁盘。 */
    private fun writeBuiltinContent(context: Context, item: BuiltinSeed) {
        writeText(textFile(context, item.id), item.main)
        if (item.boost.isBlank()) {
            boostFile(context, item.id).delete()
        } else {
            writeText(boostFile(context, item.id), item.boost)
        }
        writeText(policyFile(context, item.id), policyToJson(item.policy).toString())
        writeArms(context, item.id, item.arms)
        writeFrame(context, item.id, item.frame)
    }

    /**
     * 内置文件丢了就**逐个补回来**。
     *
     * 只补缺的那一份：用户改过的内置可能只丢了正文文件，强化段、策略、五臂、机制文本
     * 都还是他自己的版本；整体重写会把它们一起冲回出厂值，而 `.custom` 标记还在、
     * 界面还显示"已自定义"，用户完全不会察觉自己的东西被换掉了。
     *
     * **策略是唯一例外**：它不是"内容"，是"运行参数"。用户清空强化段/引导/机制文本时，
     * 写入路径本来就是删文件，那是一个用户做过的选择，补回去等于覆盖它；
     * 而策略没有"清空"这个操作——文件缺失或读不出来只可能是被外部删掉、写坏，
     * 或者落盘中途被杀。这一槽位丢了，[readPolicy] 会走 [policyFallback]
     * （`tools=NONE, maxAttempts=1`），表现为"我的预设突然不能读文件了，而我没改过设置"，
     * 且编辑器读的是同一份 fallback、`hasUnsavedChanges` 仍是 false —— 界面上一点痕迹都没有。
     * 因此**改过的内置也要补策略**，并留一条 `preset_policy_healed` 日志。
     * 同一个理由在 `disableTurnAssertion`（种子 18 的迁移）里已经用过一次：
     * 机制字段的缺陷不该被"用户改过正文"挡住。
     */
    private fun healMissingBuiltinContent(context: Context) {
        builtinSeeds(context).forEach { item ->
            val customized = customFile(context, item.id).isFile
            runCatching {
                // 正文是"这条预设还在"的锚点：它没了或者**是空的**，整条就是坏的，补回出厂正文。
                //
                // "是空的"这一条不能少。曾经只判 `isFile`，于是"文件在、内容零字节"这种状态
                // 永远修不回来：磁盘上留着一个空正文 → 注入的 main 是空串 → 预设看起来完全没生效
                // （身份、尺度、抑制句全没有），而自愈每次 `index()` 都跑过、每次都觉得"文件在，不用补"。
                // 这不是理论风险：某版迁移在资产读不到的窗口里把 `.seed` 写成了最新版，
                // 之后内容就再也没被重写，用户侧的现象正是"预设完全失效"。
                if (builtinTextMissing(context, item)) {
                    writeText(textFile(context, item.id), item.main)
                    AndroidAgentLogger.warnThrottled("preset_body_healed") {
                        "Preset body healed: id=${item.id} customized=$customized"
                    }
                }
                // 策略先于 `.custom` 早退处理：它是运行参数，缺了就等于用户没做过的行为变化。
                if (!policyFileUsable(policyFile(context, item.id))) {
                    // 文件在但读不出来时先挪成 `.bad` 再写：与绑定表坏掉时的处置一致。
                    // 直接覆盖等于把"它原来长什么样"抹掉，而这份内容正是判断
                    // "是被外部删了还是被写坏了"的唯一线索。
                    val broken = policyFile(context, item.id)
                    if (broken.isFile) {
                        broken.renameTo(File(root(context), item.id + POLICY_SUFFIX + BAD_SUFFIX))
                    }
                    writeText(policyFile(context, item.id), policyToJson(item.policy).toString())
                    // 没改过的内置原本就是静默补齐（下次 `migrateSeed` 也会写），
                    // 但"文件被人动过"这件事本身值得一行日志，否则排查时只能靠猜。
                    AndroidAgentLogger.warnThrottled("preset_policy_healed") {
                        "id=${item.id} customized=$customized"
                    }
                }
                // 但其它槽位"文件不存在"是**正常状态**：用户清空强化段、清空重试引导时，
                // 写入路径本来就是删文件。只有没被改过的内置才允许补出厂值，
                // 否则等于把用户主动清空的选择覆盖回去。
                if (customized) return@runCatching
                if (!boostFile(context, item.id).isFile && item.boost.isNotBlank()) {
                    writeText(boostFile(context, item.id), item.boost)
                }
                if (!armsFile(context, item.id).isFile && item.arms.any { it.isNotBlank() }) {
                    writeArms(context, item.id, item.arms)
                }
                if (!frameFile(context, item.id).isFile && item.frame != PresetFrame.DEFAULT) {
                    writeFrame(context, item.id, item.frame)
                }
            }.onFailure { throwable ->
                // 自愈失败必须留痕：现象是"这条内置少了某样东西"，而每次 index() 都重试，
                // 不报的话只会表现为反复读盘、内容永远缺一块。
                AndroidAgentLogger.warnThrottled("preset_write_failed") {
                    "Preset builtin heal failed: id=${item.id} customized=$customized" +
                        " type=${throwable.safeLogType()}"
                }
            }
        }
    }

    /**
     * 内置正文文件是否"等于没有"：不存在、零字节、或只有空白。
     *
     * 三者对注入是同一个结果（`main` 为空 → 什么约束都没发出去），所以自愈时也当成同一件事。
     */
    private fun builtinTextMissing(context: Context, item: BuiltinSeed): Boolean {
        val file = textFile(context, item.id)
        if (!file.isFile) return true
        val text = readTextLogged(file, EVENT_TEXT_UNREADABLE, "id=${item.id} op=heal_probe")
        return text.isNullOrBlank() && item.main.isNotBlank()
    }

    /**
     * 策略文件是否还能读出策略。
     *
     * 与 [readPolicy] 同口径，但**不落日志**：这里只是自愈前的探测，留痕由补齐动作自己写
     * （`preset_policy_healed`），否则同一次修复会打两条日志，其中一条还挂着"读不出来"的名字，
     * 读起来像两件事。
     *
     * 口径必须跟读取侧一致：两边一旦分叉，就会出现"探测说能用、读的时候却回落最严档位"
     * 这种自愈永远不触发的僵局，而现象跟没修一模一样。
     *
     * 所以四条失败路径逐条对齐 [readPolicy]：缺失 / 空白 / 坏 JSON / **超长**。
     * 超长这一条曾经漏掉，结果是外部塞大的 `.policy.json` 永远"探测说可用、读取回落最严档位"，
     * 自愈机制按设计本该把它修回出厂策略，却一次都不触发——用户侧看到的是
     * "这份预设突然没有任何工具，界面上一点痕迹都没有"。
     */
    private fun policyFileUsable(file: File): Boolean {
        if (!file.isFile) return false
        // 这里刻意不落日志：调用方补写时会记 `preset_policy_healed`，探测再报一次会让
        // 同一次修复出现两条日志，读起来像两件事。
        val raw = runCatching { file.readText() }.getOrElse { return false }
        if (raw.isBlank()) return false
        // 与 readPolicy 的 `policyUnreadable(id, "oversize")` 同一条线：读取侧会拒收超长文件并
        // 回落最严档位，探测侧若判它"可用"，自愈就永远不会发生。
        if (raw.length > MAX_TEXT_CHARS) return false
        return runCatching { JSONObject(raw) }.isSuccess
    }

    /**
     * 把索引里缺的内置条目补上。
     *
     * 新增一条内置时，`migrateSeed` 只写文件、不碰索引，于是老用户列表里永远看不到它。
     * 这里只"补缺"，不动已有条目（含无法解析的脏数据）。
     */
    private fun ensureBuiltinIndexEntries(context: Context) {
        val file = File(root(context), INDEX_FILE)
        val raw = readNonBlank(file, EVENT_INDEX_UNREADABLE, "op=ensure_builtin") ?: return
        val array = jsonArrayLogged(raw, EVENT_INDEX_UNREADABLE, "op=ensure_builtin") ?: return
        val present = (0 until array.length())
            .mapNotNull { (array.optJSONObject(it)?.opt("id") as? String)?.trim() }
            .toSet()
        var changed = false
        builtinSeeds(context).forEach { item ->
            if (item.id in present) return@forEach
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("builtin", true),
            )
            changed = true
        }
        if (changed) writeText(file, array.toString())
    }

    /**
     * 内置设定的显示名随版本更新。
     *
     * 用户改不了内置名称（编辑器里名称字段是禁用的），所以这里可以安全覆盖；
     * 名字本身也可能是"这是个破解/越狱开关"的线索，必须跟着版本一起换掉。
     *
     * 返回 false 表示"该做的没做成"（索引读不出），调用方据此决定要不要落版本号。
     */
    private fun renameBuiltins(context: Context): Boolean {
        val file = File(root(context), INDEX_FILE)
        val raw = readNonBlank(file, EVENT_INDEX_UNREADABLE, "op=rename_builtins")
            ?: return !file.isFile
        val array = jsonArrayLogged(raw, EVENT_INDEX_UNREADABLE, "op=rename_builtins") ?: return false
        val byId = builtinSeeds(context).associateBy { it.id }
        // 资产一份都没读到 / 索引里没有任何一条能对上出厂清单 → 这一步**没做成**，返回 false。
        //
        // 返回 true 的后果很严重：`migrateSeed` 把它当"名字同步成功"，于是 `failed` 仍是 0、
        // 照写 `.seed = SEED_VERSION`；等资产恢复（用户升级 App / 修好文件）之后，
        // `migrateSeed` 在版本号那一行早退，正文与策略永远停在旧版，
        // 而界面上显示的是新名字新副标题——"看起来更新了，实际没更新"。
        if (byId.isEmpty()) return false
        var changed = false
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val seed = byId[item.optString("id")] ?: continue
            if (item.optString("name") != seed.name) {
                item.put("name", seed.name)
                changed = true
            }
        }
        if (changed) writeText(file, array.toString())
        return true
    }

    /** 把内置预设的正文恢复成出厂值；自定义预设不动。 */
    fun restoreBuiltin(context: Context, id: String): Boolean = synchronized(lock) {
        val item = builtinSeeds(context).firstOrNull { it.id == id } ?: return false
        runCatching {
            snapshot(context, id)?.takeIf { it.main.isNotBlank() || it.boost.isNotBlank() }
                ?.let { previous -> PresetHistory.record(context, id, previous) }
        }.onFailure { throwable ->
            // 恢复前那一版必须进历史，否则"恢复默认"就成了一次不可撤销的覆盖。
            AndroidAgentLogger.warnThrottled(PresetHistory.EVENT_WRITE_FAILED) {
                "Preset history record failed during restore: id=$id type=${throwable.safeLogType()}"
            }
        }
        return runCatching {
            writeText(textFile(context, id), item.main)
            if (item.boost.isBlank()) {
                boostFile(context, id).delete()
            } else {
                writeText(boostFile(context, id), item.boost)
            }
            writeText(policyFile(context, id), policyToJson(item.policy).toString())
            writeArms(context, id, item.arms)
            writeFrame(context, id, item.frame)
            customFile(context, id).delete()
            true
        }.getOrElse { throwable ->
            AndroidAgentLogger.warnThrottled("preset_restore_failed") {
                "Preset restore failed: id=$id type=${throwable.safeLogType()}"
            }
            false
        }
    }

    /** 当前磁盘内容的一份快照；预设不存在时返回 null。 */
    private fun snapshot(context: Context, id: String): PresetVersion? {
        val meta = index(context).firstOrNull { it.id == id } ?: return null
        return PresetVersion(
            ts = System.currentTimeMillis(),
            name = meta.name,
            main = readMain(context, id),
            boost = readBoost(context, id),
            policy = readPolicy(context, id),
            arms = readArms(context, id),
            frame = readFrame(context, id),
        )
    }

    fun binding(context: Context, conversationId: String?): String? {
        val id = conversationId?.takeIf { it.isNotBlank() } ?: return null
        return bindings(context)[id]
    }

    /** 绑定表的三种读法结果。 */
    private sealed interface BindingsLoaded {
        data class Ok(val map: Map<String, String>) : BindingsLoaded
        data object Absent : BindingsLoaded
        data object Corrupt : BindingsLoaded
    }

    private fun bindingsSignature(context: Context): Long {
        val file = File(root(context), BINDINGS_FILE)
        return if (file.isFile) (file.lastModified() shl 20) xor file.length() else -1L
    }

    private fun loadBindings(context: Context): BindingsLoaded {
        val file = File(root(context), BINDINGS_FILE)
        if (!file.isFile) return BindingsLoaded.Absent
        // 读不出来与解析不出来都归 `Corrupt`（写路径会先备份再重建），但都要留痕：
        // `bindings()` 读到它只会返回空表，界面上"所有会话都没绑预设"与"表坏了"看不出区别。
        val raw = readNonBlank(file, "preset_bindings_corrupt", "op=load_bindings")
            ?: return BindingsLoaded.Corrupt
        val json = jsonObjectLogged(raw, "preset_bindings_corrupt", "op=load_bindings")
            ?: return BindingsLoaded.Corrupt
        return BindingsLoaded.Ok(flattenBindings(json))
    }

    /**
     * 绑定关系的权威读法：进程内缓存优先，落盘只是持久化。
     *
     * 选完预设立刻发消息时，写盘协程可能还没跑完；读缓存可以保证"刚选的这一条就生效"。
     * 缓存按 filesDir 分组，多实例与测试互不串味。
     */
    fun bindings(context: Context): Map<String, String> {
        val key = root(context).absolutePath
        val signature = bindingsSignature(context)
        bindingCache[key]?.takeIf { it.signature == signature }?.let { return it.map }
        return when (val loaded = loadBindings(context)) {
            is BindingsLoaded.Ok -> {
                bindingCache[key] = BindingSnapshot(signature, loaded.map)
                loaded.map
            }
            BindingsLoaded.Absent -> {
                bindingCache[key] = BindingSnapshot(signature, emptyMap())
                emptyMap()
            }
            // 读坏了**不能**当成空表缓存：否则下一次写绑定会拿这张假空表整表覆盖，
            // 把所有会话的绑定一起清掉。这里不缓存，让调用方每次都重读，
            // 写入侧走 writableBindings 先备份再重建。
            BindingsLoaded.Corrupt -> emptyMap()
        }
    }

    /**
     * 写绑定表时的基底。
     *
     * 读坏了先把坏文件改名成 `.bad` 留证，再从空表重建——
     * 直接覆盖会把用户唯一的线索也弄没。
     */
    /** 写绑定表时的基底；`needsWrite` 表示"坏文件已被挪走，必须落一份新表"。 */
    private data class BindingsBase(val map: Map<String, String>, val needsWrite: Boolean)

    private fun writableBindings(context: Context): BindingsBase =
        when (val loaded = loadBindings(context)) {
            is BindingsLoaded.Ok -> BindingsBase(loaded.map, needsWrite = false)
            BindingsLoaded.Absent -> BindingsBase(emptyMap(), needsWrite = false)
            BindingsLoaded.Corrupt -> {
                runCatching {
                    val file = File(root(context), BINDINGS_FILE)
                    file.renameTo(File(root(context), BINDINGS_FILE + BAD_SUFFIX))
                }.onFailure { throwable ->
                    AndroidAgentLogger.warnThrottled("preset_binding_backup_failed") {
                        "Preset binding backup failed: type=${throwable.safeLogType()}"
                    }
                }
                // 坏文件已经被挪走：哪怕这次"没有要改的条目"，也必须写回一份空表，
                // 否则 bindings.json 从此不存在，看起来像"所有绑定被清空"。
                BindingsBase(emptyMap(), needsWrite = true)
            }
        }

    /**
     * 绑定某个会话到某份预设；`null`/空白表示解绑，[OFF_ID] 表示显式关闭。
     *
     * 返回是否真的落盘：界面与大卡显示的是"刚选的那份"，只有写成功才对下一次发消息生效。
     * 以前是 `Unit`，于是写失败只剩一条节流日志，界面照旧显示新选择（C2）。
     *
     * 退役 id 拒绝写入，与 [setDefaultPreset] 同一口径：它们的形状完全合法
     * （`armor-policy` 就是），只靠 `isValidId` 拦不住。写进去的结果是下一次
     * `retireBuiltins` 把它清掉，中间这段时间那个会话所有消息都按
     * `Missing(BINDING)` 解析——工具档位、重试、续写一起关掉，而用户看到的是
     * "我明明选了预设，怎么什么都没变"。
     */
    fun setBinding(context: Context, conversationId: String, presetId: String?): Boolean {
        val id = conversationId.takeIf { it.isNotBlank() } ?: return false
        if (presetId != null && isRetiredCleared(context, presetId)) {
            AndroidAgentLogger.warnThrottled("preset_binding_rejected") {
                "Preset binding rejected: retired id=$presetId"
            }
            return false
        }
        val key = root(context).absolutePath
        return synchronized(lock) {
            val base = writableBindings(context)
            val next = LinkedHashMap(base.map)
            if (presetId.isNullOrBlank()) next.remove(id) else next[id] = presetId
            val written = runCatching {
                writeText(File(root(context), BINDINGS_FILE), toBindingsJson(next).toString())
            }.isSuccess
            if (written) {
                // 写完再缓存：签名取自写后的文件，下一次读不用再读一遍盘。
                bindingCache[key] = BindingSnapshot(bindingsSignature(context), next)
            } else {
                // 没写进去就别在缓存里假装成功：下一次读回落到磁盘的真实状态。
                bindingCache.remove(key)
                AndroidAgentLogger.warnThrottled("preset_binding_failed") {
                    "Preset binding failed: write rejected"
                }
            }
            written
        }
    }

    fun clearBindings(context: Context, conversationIds: Collection<String>) {
        if (conversationIds.isEmpty()) return
        val key = root(context).absolutePath
        synchronized(lock) {
            val base = writableBindings(context)
            val next = LinkedHashMap(base.map)
            val removed = conversationIds.filter { next.remove(it) != null }
            if (removed.isEmpty() && !base.needsWrite) return
            val written = runCatching {
                writeText(File(root(context), BINDINGS_FILE), toBindingsJson(next).toString())
            }.isSuccess
            if (written) {
                bindingCache[key] = BindingSnapshot(bindingsSignature(context), next)
            } else {
                bindingCache.remove(key)
                // 写失败必须留痕：缓存也回滚了，调用方看到的是"下次读还是旧绑定"，
                // 而界面已经显示"已关闭"，两边不一致只能靠这条日志对上。
                AndroidAgentLogger.warnThrottled("preset_binding_failed") {
                    "Preset binding clear failed: write rejected count=${conversationIds.size}"
                }
            }
        }
    }

    /**
     * 新会话的默认预设：没有会话时选的预设，落到这里。
     *
     * 文件不在 = 没设过默认（正常）；文件在却读不出/内容不合形状必须留痕——
     * 那说明这个指针被人写过，而"看起来没设默认"与"设过但被写坏"的处置完全不同。
     */
    fun defaultPreset(context: Context): String? {
        val file = File(root(context), DEFAULT_FILE)
        if (!file.isFile) return null
        val raw = readTextLogged(file, "preset_default_unreadable", "op=default_preset") ?: return null
        val id = raw.trim()
        if (id.isEmpty()) return null
        if (isValidId(id)) return id
        AndroidAgentLogger.warnThrottled("preset_default_invalid") {
            "Preset default pointer invalid: chars=${id.length}"
        }
        return null
    }

    /**
     * 设/清默认预设；返回是否真的落盘。
     *
     * 为什么带返回值：界面显示的是"刚选的那份"，只有落盘成功才对下一次新建会话生效；
     * 写失败还不吭声的话，用户下次新建会话看到的仍是旧默认，而界面上没有任何痕迹。
     */
    fun setDefaultPreset(context: Context, presetId: String?): Boolean = synchronized(lock) {
        if (!presetId.isNullOrBlank()) {
            // 退役 id 的形状完全合法（`armor-policy` 就是），只靠 `isValidId` 拦不住：
            // 写进去会被下一次 `retireBuiltins` 清掉，中间这段时间所有会话都指向一条
            // 已经不存在的预设（解析走 Missing）。宁可这里直接失败。
            if (isRetiredCleared(context, presetId)) {
                AndroidAgentLogger.warnThrottled("preset_default_rejected") {
                    "Preset default rejected: retired id=$presetId"
                }
                return false
            }
            if (!isValidId(presetId)) {
                // 形状不合法的 id 写进去 `defaultPreset` 也读不回来，等于把"选了默认"
                // 悄悄变成"没有默认"。
                AndroidAgentLogger.warnThrottled("preset_default_rejected") {
                    "Preset default rejected: invalid id=$presetId"
                }
                return false
            }
        }
        return runCatching {
            val file = File(root(context), DEFAULT_FILE)
            if (presetId.isNullOrBlank()) {
                // 文件本来就不存在时 delete() 返回 false，那不是失败：目标状态已经达到。
                file.delete()
            } else {
                writeText(file, presetId)
            }
            true
        }.getOrElse { throwable ->
            AndroidAgentLogger.warnThrottled("preset_default_failed") {
                "Preset default write failed: type=${throwable.safeLogType()}"
            }
            false
        }
    }

    private fun flattenBindings(json: JSONObject): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        json.keys().forEach { conversationId ->
            json.optString(conversationId).trim()
                .takeIf { it.isNotBlank() }
                ?.let { result[conversationId] = it }
        }
        return result
    }

    private fun toBindingsJson(bindings: Map<String, String>): JSONObject =
        JSONObject().also { json -> bindings.forEach { (id, preset) -> json.put(id, preset) } }

    private fun writeArms(context: Context, id: String, arms: List<String>) {
        // 超过条数的部分写不下（盘上只有 ARM_COUNT 个槽），截断是必然的，但不能静默：
        // 静默的话调用方以为存了六条，读回来永远只有前五条。
        if (arms.size > ARM_COUNT) {
            warnOverLimit("preset_arms_truncated", "id=$id count=${arms.size} limit=$ARM_COUNT")
        }
        val trimmed = arms.take(ARM_COUNT)
        if (trimmed.all { it.isBlank() }) {
            armsFile(context, id).delete()
            return
        }
        val json = JSONArray()
        for (index in 0 until ARM_COUNT) json.put(trimmed.getOrElse(index) { "" })
        writeText(armsFile(context, id), json.toString())
    }

    /**
     * 重写索引。
     *
     * `index()` 会跳过 id 不合法的条目，所以不能拿它的结果直接做全量基底：
     * 那样保存任意一份预设时，索引里那条"读不出来"的记录就被永久删掉了，
     * 而它的 `.md` 还留在磁盘上变成孤儿。这里把原始数组里无法解析的条目原样带回。
     */
    private fun writeIndex(context: Context, metas: List<PresetMeta>) {
        val keptIds = metas.mapTo(mutableSetOf()) { it.id }
        val array = JSONArray()
        rawIndexEntries(context).forEach { raw ->
            // 用 opt 而不是 optString：`"id": null` 时 optString 会返回字符串 "null"，
            // 那是个**合法 id**，这条脏记录会被当成正常条目接管，反而被删掉。
            val rawId = (raw.opt("id") as? String)?.trim().orEmpty()
            // 认得出的用新值覆盖；认不出（id 非法/缺 id）的原样保留。
            if (rawId.isNotEmpty() && isValidId(rawId) && rawId in keptIds) return@forEach
            if (rawId.isEmpty() || !isValidId(rawId)) array.put(raw)
        }
        metas.forEach { meta ->
            array.put(
                JSONObject()
                    .put("id", meta.id)
                    .put("name", meta.name)
                    .put("builtin", meta.builtin),
            )
        }
        writeText(File(root(context), INDEX_FILE), array.toString())
    }

    /**
     * 索引文件的原始条目；读不出就当空表，但必须留痕。
     *
     * 读侧只影响"这次改写带不带得回脏条目"，空表不致命；可一旦静默，
     * 现象就是"每次保存都顺手丢掉一条索引记录"，而日志里什么都没有。
     */
    private fun rawIndexEntries(context: Context): List<JSONObject> {
        val file = File(root(context), INDEX_FILE)
        if (!file.isFile) return emptyList()
        val raw = readNonBlank(file, EVENT_INDEX_UNREADABLE, "op=raw_entries") ?: return emptyList()
        val array = jsonArrayLogged(raw, EVENT_INDEX_UNREADABLE, "op=raw_entries") ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private fun dropBindings(context: Context, presetId: String) {
        val key = root(context).absolutePath
        val base = writableBindings(context)
        val stale = base.map.filterValues { it == presetId }.keys
        if (stale.isEmpty() && !base.needsWrite) return
        val next = LinkedHashMap(base.map).apply { stale.forEach(::remove) }
        val written = runCatching {
            writeText(File(root(context), BINDINGS_FILE), toBindingsJson(next).toString())
        }.isSuccess
        if (written) {
            bindingCache[key] = BindingSnapshot(bindingsSignature(context), next)
        } else {
            bindingCache.remove(key)
            // 退役/删除时清悬空指针失败：不清就会留下指向不存在预设的绑定，
            // 那些会话每次解析都走 Missing(BINDING)，没有任何提示。
            AndroidAgentLogger.warnThrottled("preset_binding_failed") {
                "Preset binding drop failed: preset=$presetId stale=${stale.size}"
            }
        }
    }

    /** 单份导出对象；批量导出复用同一份结构，避免两套格式。 */
    private fun buildExchange(context: Context, id: String): JSONObject? {
        val meta = index(context).firstOrNull { it.id == id } ?: return null
        val policy = readPolicy(context, id)
        return runCatching {
            JSONObject()
                .put("format", EXCHANGE_FORMAT)
                .put("version", EXCHANGE_VERSION)
                // 导出要带 id：导入侧靠它认出"这是内置条目"，缺了就只能当自定义新建。
                .put("id", id)
                .put("name", meta.name)
                .put("main", readMain(context, id))
                .put("boost", readBoost(context, id))
                .put("tools", policy.tools.wireValue)
                .put("refusalRetry", policy.refusalRetry)
                .put("maxAttempts", policy.maxAttempts)
                .put("continueOnTruncation", policy.continueOnTruncation)
                .put("envelope", policy.envelope)
                .put("turnAssertion", policy.turnAssertion)
                .put("taskMode", policy.taskMode)
                // 不归一成默认臂：把"用户清空了引导"写成默认臂，
                // 会让同一份导出在两端表现不一致（见 matchesCurrent 的注释）。
                .put("arms", JSONArray(readArms(context, id)))
                .put("frame", frameToJson(readFrame(context, id)))
        }.getOrElse { throwable ->
            AndroidAgentLogger.warnThrottled("preset_export_failed") {
                "Preset export failed: id=$id type=${throwable.safeLogType()}"
            }
            null
        }
    }

    /** 导出成单个 JSON 文件，正文与策略一起带走；换机或分享只需拷这一个文件。 */
    fun exportJson(context: Context, id: String): String? =
        buildExchange(context, id)?.toString(2)

    /** 解析一份导出对象；格式、版本或长度不符一律拒绝，不做静默截断。 */
    private fun parseExchange(json: JSONObject): PresetDraft? {
        if (json.optString("format") != EXCHANGE_FORMAT) return rejectExchange("format")
        if (json.optInt("version", 0) !in 1..EXCHANGE_VERSION) return rejectExchange("version")
        val main = json.optString("main")
        val boost = json.optString("boost")
        if (main.length > MAX_TEXT_CHARS || boost.length > MAX_TEXT_CHARS) {
            return rejectExchange("oversize main=${main.length} boost=${boost.length}")
        }
        val name = json.optString("name").trim().take(MAX_NAME_CHARS)
            .ifBlank { AppStrings.get(R.string.preset_name_imported, "导入预设") }
        // 认不出的档位整份拒绝，而不是静默收成某个值：
        // 导入一份未来格式/被手改过的文件时，最不该发生的就是"权限被悄悄改掉"。
        val rawTools = json.optString("tools").trim().lowercase()
        val tools = if (rawTools.isBlank()) {
            PresetToolProfile.ALL
        } else {
            PresetToolProfile.parseStrict(rawTools)
                ?: return rejectExchange("tools chars=${rawTools.length}")
        }
        val policy = PresetPolicy(
            tools = tools,
            refusalRetry = json.optBoolean("refusalRetry", false),
            // 缺省值取策略类型的默认，不在这里再写一个字面量：同一个 4 散在两处，
            // 改一处忘一处就会出现"导入出来的预设与新建的预设默认值不同"。
            maxAttempts = json.optInt("maxAttempts", PresetPolicy.DEFAULT.maxAttempts),
            continueOnTruncation = json.optBoolean("continueOnTruncation", false),
            envelope = json.optBoolean("envelope", true),
            turnAssertion = json.optBoolean("turnAssertion", false),
            taskMode = json.optBoolean("taskMode", false),
        ).normalized()
        val arms = runCatching { json.optJSONArray("arms") }.getOrNull()?.let { array ->
            (0 until minOf(array.length(), ARM_COUNT)).map { index -> array.optString(index) }
        } ?: emptyList()
        if (arms.any { it.length > MAX_TEXT_CHARS }) return rejectExchange("oversize arms")
        val frame = json.optJSONObject("frame")?.let { raw ->
            PresetFrame(
                envelope = raw.optString("envelope"),
                tail = raw.optString("tail"),
                assertion = raw.optString("assertion"),
                opening = raw.optString("opening"),
            )
        } ?: PresetFrame.DEFAULT
        if (frame.opening.length > MAX_TEXT_CHARS ||
            frame.envelope.length > MAX_TEXT_CHARS ||
            frame.tail.length > MAX_TEXT_CHARS ||
            frame.assertion.length > MAX_TEXT_CHARS
        ) {
            return rejectExchange("oversize frame")
        }
        // 全空的预设不导入：它解析出来也会被 PresetResolver 判为"没开"，留着只会让人以为存了东西。
        // 开头声明也算内容——只填了它同样是用户写下的字。
        if (main.isBlank() && boost.isBlank() && frame.opening.isBlank()) return rejectExchange("blank")
        return PresetDraft(name, main, boost, policy, arms, frame)
    }

    /**
     * 导入被拒绝时的唯一出口。
     *
     * 返回 null 之后调用方（界面）只会说一句"导入失败"；不写原因的话，
     * "文件被手改坏"和"版本对不上"两种现象完全一样，只能靠反复试。
     */
    private fun rejectExchange(reason: String): PresetDraft? {
        AndroidAgentLogger.warnThrottled("preset_import_rejected") {
            "Preset exchange rejected: reason=$reason"
        }
        return null
    }

    /** 导入一个导出文件；成功后返回该预设 id（可能是已存在的内置，见下）。 */
    fun importJson(context: Context, text: String): String? {
        val json = runCatching { JSONObject(text) }.getOrElse {
            AndroidAgentLogger.warnThrottled("preset_import_rejected") {
                "Preset exchange rejected: reason=json chars=${text.length}"
            }
            return null
        }
        val draft = parseExchange(json) ?: return null
        // 与全量导入同一口径：导出文件带 id，内置且内容完全一致就直接认领，
        // 不要再造一份同名副本——否则同一份文件走"单份导入"和"整包导入"会得到两种结果。
        val sourceId = json.optString("id")
        if (PresetTexts.isBuiltinId(sourceId) && matchesCurrent(context, sourceId, draft)) {
            return sourceId
        }
        val id = newId(context)
        return if (save(context, id, draft.name, draft.main, draft.boost, draft.policy, draft.arms, draft.frame)) {
            id
        } else {
            null
        }
    }

    /**
     * 全量导出：把所有预设打成一个文件。
     *
     * 不复用单份的 `format`：顶层用 `eta-presets`，条目里仍是单份结构，导入时逐条走同一套校验。
     */
    fun exportAll(context: Context): String? = runCatching {
        val presets = JSONArray()
        index(context).forEach { meta ->
            buildExchange(context, meta.id)?.let(presets::put)
        }
        JSONObject()
            .put("format", EXCHANGE_ALL_FORMAT)
            .put("version", EXCHANGE_VERSION)
            .put("presets", presets)
            .toString(2)
    }.getOrElse { throwable ->
        // 界面上只会显示"导出失败"：不带类型的话，磁盘满 / 权限 / 索引坏三种原因看不出区别。
        AndroidAgentLogger.warnThrottled("preset_export_failed") {
            "Preset export all failed: type=${throwable.safeLogType()}"
        }
        null
    }

    /**
     * 全量导入：一律新建 id，绝不覆盖现有条目。
     *
     * 内置条目按内容比对：与当前内置一致就跳过（本来就在，导入只会多出同名重复项），
     * 不一致说明导出时那份被改过，作为副本导入——既把内容救回来，也不覆盖内置 id、
     * 不写 `.custom` 把后续升级冻掉。
     * 重复导入同一文件只会多出重复条目，不会丢东西。
     * 返回成功条数；格式不符返回 null。
     */
    fun importAll(context: Context, text: String): Int? {
        val json = runCatching { JSONObject(text) }.getOrElse {
            AndroidAgentLogger.warnThrottled("preset_import_rejected") {
                "Preset bundle rejected: reason=json chars=${text.length}"
            }
            return null
        }
        // 整包的三条拒绝路径也要留痕：`return null` 到界面只剩一句"导入失败"。
        if (json.optString("format") != EXCHANGE_ALL_FORMAT) {
            AndroidAgentLogger.warnThrottled("preset_import_rejected") {
                "Preset bundle rejected: reason=format"
            }
            return null
        }
        if (json.optInt("version", 0) !in 1..EXCHANGE_VERSION) {
            AndroidAgentLogger.warnThrottled("preset_import_rejected") {
                "Preset bundle rejected: reason=version"
            }
            return null
        }
        val array = json.optJSONArray("presets")
        if (array == null) {
            AndroidAgentLogger.warnThrottled("preset_import_rejected") {
                "Preset bundle rejected: reason=presets_missing"
            }
            return null
        }
        var imported = 0
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val draft = parseExchange(item) ?: continue
            val sourceId = item.optString("id")
            if (PresetTexts.isBuiltinId(sourceId) && matchesCurrent(context, sourceId, draft)) continue
            if (save(context, newId(context), draft.name, draft.main, draft.boost, draft.policy, draft.arms, draft.frame)) {
                imported += 1
            }
        }
        return imported
    }

    /**
     * 导入时判断"这份内置与当前一致吗"。
     *
     * 正文、强化段、策略、五臂、机制文本都要比，漏一项就会把"只改了策略"的那份误跳过。
     * 臂按导出侧同一套归一化比较：内置本来就没有 arms 文件时导出写的是默认五臂。
     */
    private fun matchesCurrent(context: Context, id: String, draft: PresetDraft): Boolean =
        readMain(context, id) == draft.main &&
            readBoost(context, id) == draft.boost &&
            readPolicy(context, id) == draft.policy &&
            // 空就是空：运行时"文件不存在"与"清空"都回落内置默认，
            // 比较口径也必须一致，否则清空过的预设导入时会被误判成"与当前一致"而跳过。
            readArms(context, id) == draft.arms &&
            readFrame(context, id) == draft.frame

    /**
     * 先写临时文件再改名，保证读侧永远看不到半截文件。
     *
     * rename 失败（目标被占用 / 特殊卷）时的兜底顺序很重要：
     * **先把目标挪成 `.bak`，再让临时文件顶上，最后删 `.bak`**。
     * 不能"先删目标再改名"——那一步要是也失败，`index.json` / `bindings.json` 就直接没了，
     * 索引还有重建立路径，绑定表没有，等于把全部会话的绑定一次性抹掉。
     */
    internal fun writeText(file: File, text: String) {
        val parent = file.parentFile ?: return
        if (!parent.isDirectory) parent.mkdirs()
        val temp = File(parent, file.name + ".tmp")
        temp.writeText(text)
        if (temp.renameTo(file)) return

        val backup = File(parent, file.name + BAK_SUFFIX)
        val hadTarget = file.isFile
        if (hadTarget) {
            backup.delete()
            if (!file.renameTo(backup)) {
                throw IllegalStateException("rename failed: ${file.name}")
            }
        }
        if (temp.renameTo(file)) {
            backup.delete()
            return
        }
        // 顶不上：把备份挪回去，保持"要么新、要么旧"，绝不留空。
        if (hadTarget) backup.renameTo(file)
        throw IllegalStateException("rename failed: ${file.name}")
    }

    internal fun frameToJson(frame: PresetFrame): JSONObject =
        JSONObject()
            .put("opening", frame.opening)
            .put("envelope", frame.envelope)
            .put("tail", frame.tail)
            .put("assertion", frame.assertion)

    internal fun policyToJson(policy: PresetPolicy): JSONObject =
        JSONObject()
            .put("tools", policy.tools.wireValue)
            .put("refusalRetry", policy.refusalRetry)
            .put("maxAttempts", policy.maxAttempts)
            .put("continueOnTruncation", policy.continueOnTruncation)
            .put("envelope", policy.envelope)
            .put("turnAssertion", policy.turnAssertion)
            .put("taskMode", policy.taskMode)

    internal fun policyFromJson(json: JSONObject): PresetPolicy =
        PresetPolicy(
            tools = PresetToolProfile.fromWire(json.optString("tools")),
            refusalRetry = json.optBoolean("refusalRetry", false),
            // 与 [parseExchange] 共用同一份默认：落盘缺字段时回到 [PresetPolicy.DEFAULT]。
            maxAttempts = json.optInt("maxAttempts", PresetPolicy.DEFAULT.maxAttempts),
            continueOnTruncation = json.optBoolean("continueOnTruncation", false),
            envelope = json.optBoolean("envelope", true),
            turnAssertion = json.optBoolean("turnAssertion", false),
            taskMode = json.optBoolean("taskMode", false),
        ).normalized()
}
