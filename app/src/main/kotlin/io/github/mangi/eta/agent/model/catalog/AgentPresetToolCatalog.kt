package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * 会话预设的自助工具：让模型用正规工具读写预设，而不是去动数据库或文件系统。
 *
 * 设计约束：
 * - 只暴露预设这一层语义，模型拿不到文件路径，也不需要知道存储布局；
 * - 读工具（list/read）与写工具分开声明，`PresetToolProfile.READ_ONLY` 依赖这个划分；
 * - 所有写入都走 `PresetStore.save`，与界面同一条校验路径（长度上限、原子写、历史快照）。
 */
internal object AgentPresetToolCatalog {

    const val LIST = "preset_list"
    const val READ = "preset_read"
    const val UPDATE = "preset_update"
    const val CREATE = "preset_create"
    const val BIND = "preset_bind"

    val names: Set<String> = setOf(LIST, READ, UPDATE, CREATE, BIND)

    /** 只读工具：给 `PresetToolProfile.READ_ONLY` 做判定用。 */
    val reads: Set<String> = setOf(LIST, READ)

    /**
     * 模型不知道"预设"是什么结构，光看参数名会乱填。
     *
     * 这段说明只在 preset_list 的返回里带一份，不放进每次请求都要发的工具描述里（那要额外付 token）。
     */
    const val GUIDE: String =
        "预设会被当作系统消息注入，不是普通笔记。" +
            "main=正文（身份、判断方式、输出规范），作为系统消息紧随基础提示词之后；" +
            "boost=强化段，贴在系统提示最尾部；" +
            "envelope=是否用 <session_preset> 信封包住正文并声明优先级；" +
            "turn_assertion=是否在每轮用户消息末尾追加一句重申；" +
            "arms=模型拒绝时依次升级的四条引导，第 3 条会贴到用户消息后面当续写种子；" +
            "tools=本会话模型可见的工具档位（all/read/none）。" +
            "不清楚怎么写就先 preset_read 一个内置预设当范例；修改时只传需要变的字段。"

    /** 每次返回新对象：JSONObject 可变，共享实例会让所有字段拿到同一个 description。 */
    private fun text(description: String): JSONObject =
        JSONObject().put("type", "string").put("maxLength", 40_000).put("description", description)

    fun appendTo(tools: JSONArray) {
        tools
            .put(
                AgentToolSchema.function(
                    name = LIST,
                    description = "列出这台设备上的会话预设（id、名称、是否内置、字节数），" +
                        "返回值里的 guide 说明了预设各字段的真实语义。引用某个预设 id 之前先调用它。",
                    parameters = JSONObject()
                        .put("type", "object")
                        .put("properties", JSONObject()),
                ),
            )
            .put(
                AgentToolSchema.function(
                    name = READ,
                    description = "读取一份预设的完整内容：正文、强化段、运行策略、四条重试臂与机制文本覆盖。" +
                        "修改前先读，避免覆盖用户已写的内容。",
                    parameters = JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put("preset_id", JSONObject().put("type", "string").put("description", "预设 id，来自 preset_list。")),
                        )
                        .put("required", JSONArray().put("preset_id")),
                ),
            )
            .put(
                AgentToolSchema.function(
                    name = UPDATE,
                    description = "修改一份已存在的预设：只传需要改的字段，未传的保持不变。" +
                        "字段语义见 preset_list 返回的 guide。修改内置预设会留下「已自定义」标记，之后不再跟随内置文案升级；" +
                        "内置预设不能改名，需要新名字就先 preset_create 复制一份。",
                    parameters = JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put("preset_id", JSONObject().put("type", "string").put("description", "预设 id，来自 preset_list。"))
                                .put("name", JSONObject().put("type", "string").put("maxLength", 40).put("description", "预设名称。"))
                                .put("main", text("正文：身份、判断方式、输出规范。留空表示清空正文。"))
                                .put("boost", text("强化段：贴在系统提示最尾部的一段话。"))
                                .put("tools", JSONObject().put("type", "string").put("enum", JSONArray().put("all").put("read").put("none"))
                                    .put("description", "模型可见工具档位：all / read / none。"))
                                .put("refusal_retry", JSONObject().put("type", "boolean").put("description", "模型拒绝时是否自动换臂重试。"))
                                .put("max_attempts", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 5)
                                    .put("description", "重试次数上限。"))
                                .put("continue_on_truncation", JSONObject().put("type", "boolean").put("description", "输出被截断时是否续写。"))
                                .put("envelope", JSONObject().put("type", "boolean").put("description", "是否包裹绑定信封与尾部回执。"))
                                .put("turn_assertion", JSONObject().put("type", "boolean").put("description", "是否每轮追加重申。"))
                                .put("arms", JSONObject().put("type", "array").put("maxItems", 4)
                                    .put("items", JSONObject().put("type", "string").put("maxLength", 40_000))
                                    .put("description", "四条递进重试引导；第 3 条是真 seed。传空数组表示恢复内置默认。"))
                                .put("frame_envelope", text("机制层：信封声明，留空用内置措辞。"))
                                .put("frame_tail", text("机制层：尾部回执，留空用内置措辞。"))
                                .put("frame_assertion", text("机制层：每轮重申，留空用内置措辞。")),
                        )
                        .put("required", JSONArray().put("preset_id")),
                ),
            )
            .put(
                AgentToolSchema.function(
                    name = CREATE,
                    description = "新建一份自定义预设：从空开始、从内置模板克隆、或复制现有预设。" +
                        "字段语义见 preset_list 返回的 guide。",
                    parameters = JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put("name", JSONObject().put("type", "string").put("maxLength", 40).put("description", "预设名称。"))
                                .put("from_id", JSONObject().put("type", "string").put("description", "可选：克隆来源的预设 id。"))
                                .put("template_id", JSONObject().put("type", "string").put("description", "可选：内置模板 id。"))
                                .put("main", text("可选：直接写入正文。")),
                        )
                        .put("required", JSONArray().put("name")),
                ),
            )
            .put(
                AgentToolSchema.function(
                    name = BIND,
                    description = "把预设绑定到当前会话（scope=conversation），或设为全局默认（scope=default）。" +
                        "当前没有会话时只能设默认；preset_id 传 off 表示关闭该会话的预设。",
                    parameters = JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put("preset_id", JSONObject().put("type", "string").put("description", "预设 id，或 off。"))
                                .put("scope", JSONObject().put("type", "string").put("enum", JSONArray().put("conversation").put("default"))
                                    .put("description", "conversation（默认）：绑定当前会话；default：设为全局默认。")),
                        )
                        .put("required", JSONArray().put("preset_id")),
                ),
            )
    }
}
