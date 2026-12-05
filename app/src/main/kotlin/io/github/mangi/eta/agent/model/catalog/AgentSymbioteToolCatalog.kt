package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * `app_operate` 与 `symbiote` 两个工具对模型可见的声明。
 *
 * 只描述能力，不含执行逻辑；执行在 AgentLocalTools 中分发。
 */
internal object AgentSymbioteToolCatalog {

    fun appendTo(tools: JSONArray) {
        tools
            .put(
                AgentToolSchema.function(
                    name = "app_operate",
                    description = "Operate an app directly inside its own process through Symbiote. " +
                        "Faster and more reliable than accessibility clicks: it can dump the live view tree, " +
                        "tap by text or id, type text, scroll, press keys, call internal methods by reflection, " +
                        "read private files, and query read-only SQLite. " +
                        "The target package must be selected in LSPosed scope and running with the Symbiote bridge ready. " +
                        "Use action=launch first if the app is not running.",
                    parameters = JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "package",
                                    JSONObject()
                                        .put("type", "string")
                                        .put("description", "Target package name, e.g. com.dragon.read.")
                                )
                                .put(
                                    "action",
                                    JSONObject()
                                        .put("type", "string")
                                        .put(
                                            "enum",
                                            JSONArray(
                                                listOf(
                                                    "dump", "find", "tap", "long_press", "input",
                                                    "scroll", "key", "invoke", "read", "query_db",
                                                    "launch", "stop", "info",
                                                )
                                            )
                                        )
                                        .put(
                                            "description",
                                            "dump: return the current view tree. " +
                                                "find: locate a single view. " +
                                                "tap: click a view by text/id/index. " +
                                                "long_press: long click a view. " +
                                                "input: set text on an EditText. " +
                                                "scroll: scroll the nearest scrollable container. " +
                                                "key: dispatch a key event (back/home/enter/delete/search/recents). " +
                                                "invoke: call a method by reflection. " +
                                                "read: read a file under the app private dir. " +
                                                "query_db: run a read-only SELECT. " +
                                                "launch/stop/info: app lifecycle and metadata."
                                        )
                                )
                                .put("text", JSONObject().put("type", "string").put("description", "Match view text (contains, case-insensitive)."))
                                .put("id", JSONObject().put("type", "string").put("description", "Match view resource id, full or suffix after :id/."))
                                .put("index", JSONObject().put("type", "integer").put("description", "Match the n-th visible view from dump order."))
                                .put("value", JSONObject().put("type", "string").put("description", "Text to input."))
                                .put("submit", JSONObject().put("type", "boolean").put("description", "Press ENTER after input. Default false."))
                                .put("direction", JSONObject().put("type", "string").put("enum", JSONArray(listOf("up", "down", "left", "right"))).put("description", "Scroll direction."))
                                .put("amount", JSONObject().put("type", "integer").put("description", "Scroll distance in pixels. Default 800."))
                                .put("key", JSONObject().put("type", "string").put("enum", JSONArray(listOf("back", "home", "enter", "delete", "search", "recents"))).put("description", "Key to dispatch."))
                                .put("class", JSONObject().put("type", "string").put("description", "Fully qualified class name for invoke."))
                                .put("method", JSONObject().put("type", "string").put("description", "Method name for invoke."))
                                .put("args", JSONObject().put("type", "array").put("description", "Positional arguments for invoke; numbers and booleans are preserved.").put("items", JSONObject()))
                                .put("path", JSONObject().put("type", "string").put("description", "Path relative to /data/data/<package>/ for read."))
                                .put("db", JSONObject().put("type", "string").put("description", "Database path relative to /data/data/<package>/ for query_db."))
                                .put("sql", JSONObject().put("type", "string").put("description", "SELECT statement for query_db."))
                                .put("limit", JSONObject().put("type", "integer").put("description", "Max rows for query_db. Default 100."))
                        )
                        .put("required", JSONArray(listOf("package", "action")))
                )
            )
            .put(
                AgentToolSchema.function(
                    name = "symbiote",
                    description = "Manage Symbiote extensions for an app. " +
                        "list: show installed extensions. " +
                        "install: register an extension id for a target package. " +
                        "remove: unregister it. " +
                        "toggle: enable or disable it. " +
                        "Installing only updates the index; restart the target app for it to take effect.",
                    parameters = JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "action",
                                    JSONObject()
                                        .put("type", "string")
                                        .put("enum", JSONArray(listOf("list", "install", "remove", "toggle")))
                                        .put("description", "Operation to perform.")
                                )
                                .put("package", JSONObject().put("type", "string").put("description", "Target package name."))
                                .put("id", JSONObject().put("type", "string").put("description", "Extension id, e.g. tomato-noads."))
                                .put("enabled", JSONObject().put("type", "boolean").put("description", "For toggle: true to enable, false to disable."))
                        )
                        .put("required", JSONArray(listOf("action")))
                )
            )
    }
}
