package io.github.mangi.eta.agent.symbiote

import android.app.Activity
import android.database.sqlite.SQLiteDatabase
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import io.github.mangi.eta.core.ModuleLogger
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 在目标应用进程内执行的通用操作引擎。
 *
 * 所有 View 操作都会投递到主线程；反射、读文件、查库在调用线程执行。
 * 每个入口都返回 JSONObject，错误统一为 {"error":{"code":..,"message":..}}。
 */
internal class SymbioteEngine(
    private val packageName: String,
    private val classLoader: ClassLoader,
    private val logger: ModuleLogger,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        // 所有遍历共用同一深度，保证 dump 与 findView(index) 的序号一致。
        private const val MAX_DEPTH = 60
        // 单文件读取上限，避免把目标应用的大文件读进内存。
        private const val MAX_READ_BYTES = 2L * 1024 * 1024
    }

    // ------------------------------------------------------------------ dump

    fun dump(filter: String? = null): JSONObject =
        onMainThread {
            val activity = currentActivity()
                ?: return@onMainThread error("NO_ACTIVITY", "当前没有前台 Activity")
            val nodes = JSONArray()
            val counter = intArrayOf(0)
            collect(activity.window.decorView, 0, MAX_DEPTH, filter, nodes, counter)
            JSONObject()
                .put("activity", activity.javaClass.name)
                .put("nodes", nodes)
        }

    /**
     * [counter] 维护全量节点序号，[filter] 只决定是否输出该节点。
     * 这样 `dump(filter=...)` 返回的 index 与 `findView(index)` 的全量遍历保持一致。
     */
    private fun collect(
        view: View,
        depth: Int,
        maxDepth: Int,
        filter: String?,
        out: JSONArray,
        counter: IntArray,
    ) {
        if (depth > maxDepth || !view.isShown) return
        val text = viewText(view)
        val id = viewId(view)
        if (text.isNotBlank() || id.isNotBlank()) {
            val index = counter[0]++
            val matched = filter.isNullOrBlank() || text.contains(filter, ignoreCase = true)
            if (matched) {
                val rect = Rect()
                view.getGlobalVisibleRect(rect)
                out.put(
                    JSONObject()
                        .put("index", index)
                        .put("text", text)
                        .put("id", id)
                        .put("class", view.javaClass.name)
                        .put("bounds", JSONArray(listOf(rect.left, rect.top, rect.right, rect.bottom)))
                        .put("clickable", view.isClickable)
                        .put("editable", view is EditText)
                        .put("visible", view.isShown),
                )
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collect(view.getChildAt(i), depth + 1, maxDepth, filter, out, counter)
            }
        }
    }

    // ------------------------------------------------------------------ find

    fun find(target: JSONObject): JSONObject =
        onMainThread {
            val view = findView(target)
                ?: return@onMainThread error("NOT_FOUND", "找不到控件: ${describeTarget(target)}")
            JSONObject().put("found", true).put("node", describe(view))
        }

    // ------------------------------------------------------------------- tap

    fun tap(target: JSONObject): JSONObject =
        onMainThread {
            val view = findView(target)
                ?: return@onMainThread error("NOT_FOUND", "找不到控件: ${describeTarget(target)}")
            val clicked = performClickWithFallback(view)
            if (clicked) {
                JSONObject().put("ok", true).put("clicked", describe(view))
            } else {
                error("NOT_CLICKABLE", "控件不可点击: ${describeTarget(target)}, class=${view.javaClass.name}")
            }
        }

    /**
     * 先尝试自身 performClick；不可点击时向上找最近的可点击父容器。
     * 仍然失败时返回 false，由调用方决定是否降级到坐标点击。
     */
    private fun performClickWithFallback(view: View): Boolean {
        var current: View? = view
        var guard = 0
        while (current != null && guard < 8) {
            if (current.isClickable && current.performClick()) return true
            current = current.parent as? View
            guard++
        }
        return false
    }

    // ------------------------------------------------------------ long press

    fun longPress(target: JSONObject): JSONObject =
        onMainThread {
            val view = findView(target)
                ?: return@onMainThread error("NOT_FOUND", "找不到控件: ${describeTarget(target)}")
            val pressed = view.performLongClick()
            if (pressed) {
                JSONObject().put("ok", true).put("pressed", describe(view))
            } else {
                error(
                    "NOT_LONG_CLICKABLE",
                    "控件不可长按: ${describeTarget(target)}, class=${view.javaClass.name}"
                )
            }
        }

    // ----------------------------------------------------------------- input

    fun input(target: JSONObject, value: String, submit: Boolean): JSONObject =
        onMainThread {
            val edit = findView(target) as? EditText
                ?: return@onMainThread error("NOT_EDITABLE", "目标不是输入框: ${describeTarget(target)}")
            edit.setText(value)
            val length = edit.text?.length ?: 0
            edit.setSelection(length)
            if (submit) {
                edit.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
            }
            JSONObject().put("ok", true)
        }

    // ---------------------------------------------------------------- scroll

    fun scroll(direction: String, amount: Int): JSONObject =
        onMainThread {
            val root = currentActivity()?.window?.decorView
                ?: return@onMainThread error("NO_ACTIVITY", "当前没有前台 Activity")
            val scrollable = findScrollable(root)
                ?: return@onMainThread error("NOT_SCROLLABLE", "没有可滚动容器")
            val step = amount.coerceIn(1, 10_000)
            val (dx, dy) = when (direction.lowercase()) {
                "up" -> 0 to step
                "down" -> 0 to -step
                "left" -> step to 0
                "right" -> -step to 0
                else -> return@onMainThread error("INVALID_ARGUMENT", "direction 只能是 up/down/left/right")
            }
            scrollable.scrollBy(dx, dy)
            JSONObject().put("ok", true).put("moved", dx != 0 || dy != 0)
        }

    // ------------------------------------------------------------------- key

    fun key(key: String): JSONObject =
        onMainThread {
            val activity = currentActivity()
                ?: return@onMainThread error("NO_ACTIVITY", "当前没有前台 Activity")
            if (key.equals("home", ignoreCase = true)) {
                val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
                    .addCategory(android.content.Intent.CATEGORY_HOME)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                activity.startActivity(intent)
                return@onMainThread JSONObject().put("ok", true)
            }
            if (key.equals("back", ignoreCase = true)) {
                activity.onBackPressed()
                return@onMainThread JSONObject().put("ok", true)
            }
            val code = when (key.lowercase()) {
                "enter" -> KeyEvent.KEYCODE_ENTER
                "delete" -> KeyEvent.KEYCODE_DEL
                "search" -> KeyEvent.KEYCODE_SEARCH
                "recents" -> KeyEvent.KEYCODE_APP_SWITCH
                else -> return@onMainThread error("INVALID_ARGUMENT", "不支持的按键: $key")
            }
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            JSONObject().put("ok", true)
        }

    // ---------------------------------------------------------------- invoke

    fun invoke(className: String, methodName: String, args: JSONArray?, instance: Any?): JSONObject =
        runCatching {
            val clazz = Class.forName(className, false, classLoader)
            val method = findMethod(clazz, methodName, args?.length() ?: 0)
                ?: return error(
                    "METHOD_NOT_FOUND",
                    "方法不存在: class=$className, method=$methodName, args=${args?.length() ?: 0}",
                )
            method.isAccessible = true
            val result = method.invoke(instance, *toArgs(args))
            JSONObject().put("ok", true).put("result", result?.toString().orEmpty())
        }.getOrElse { throwable ->
            error(
                "INVOKE_FAILED",
                "class=$className, method=$methodName, " +
                    "error=${throwable.cause?.javaClass?.simpleName ?: throwable.javaClass.simpleName}: " +
                    "${throwable.cause?.message ?: throwable.message}",
            )
        }

    // ------------------------------------------------------------------ read

    fun read(path: String): JSONObject =
        runCatching {
            if (path.startsWith("/")) {
                return error("PATH_DENIED", "路径必须是相对路径: $path")
            }
            val root = File("/data/data/$packageName").canonicalFile
            val file = File(root, path).canonicalFile
            if (!file.path.startsWith(root.path + File.separator) && file.path != root.path) {
                return error("PATH_DENIED", "路径越界: $path")
            }
            if (!file.isFile) return error("NOT_FOUND", "文件不存在: $path")
            if (file.length() > MAX_READ_BYTES) {
                return error("FILE_TOO_LARGE", "文件超过 2MB: ${file.length()}")
            }
            val bytes = file.readBytes()
            JSONObject()
                .put("ok", true)
                .put("content", decode(bytes))
                .put("size", bytes.size)
        }.getOrElse { throwable ->
            error("READ_FAILED", "path=$path, error=${throwable.javaClass.simpleName}: ${throwable.message}")
        }

    // --------------------------------------------------------------- queryDb

    fun queryDb(db: String, sql: String, limit: Int): JSONObject =
        runCatching {
            if (db.startsWith("/")) {
                return error("PATH_DENIED", "数据库路径必须是相对路径: $db")
            }
            val normalized = sql.trim()
            if (!normalized.startsWith("select", ignoreCase = true)) {
                return error("SQL_DENIED", "只允许 SELECT")
            }
            if (normalized.contains(";")) {
                return error("SQL_DENIED", "不允许多语句")
            }
            val root = File("/data/data/$packageName").canonicalFile
            val file = File(root, db).canonicalFile
            if (!file.path.startsWith(root.path + File.separator)) {
                return error("PATH_DENIED", "数据库路径越界")
            }
            if (!file.isFile) return error("NOT_FOUND", "数据库不存在: $db")

            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
                val maxRows = limit.coerceIn(1, 500)
                database.rawQuery(normalized, null).use { cursor ->
                    val columns = JSONArray()
                    cursor.columnNames.forEach { columns.put(it) }
                    val rows = JSONArray()
                    while (cursor.moveToNext() && rows.length() < maxRows) {
                        val row = JSONArray()
                        for (i in cursor.columnNames.indices) {
                            val value = runCatching { cursor.getString(i) }.getOrNull() ?: ""
                            row.put(value)
                        }
                        rows.put(row)
                    }
                    JSONObject().put("ok", true).put("columns", columns).put("rows", rows)
                }
            }
        }.getOrElse { throwable ->
            error("DB_FAILED", "db=$db, error=${throwable.javaClass.simpleName}: ${throwable.message}")
        }

    // ------------------------------------------------------------- internals

    private fun <T> onMainThread(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val holder = AtomicReference<T>()
        val failure = AtomicReference<Throwable>()
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                holder.set(block())
            } catch (throwable: Throwable) {
                failure.set(throwable)
                logger.warn("Symbiote 主线程执行失败: ${throwable.message}")
            } finally {
                latch.countDown()
            }
        }
        if (!latch.await(3, TimeUnit.SECONDS)) {
            @Suppress("UNCHECKED_CAST")
            return error("TIMEOUT", "主线程操作超时") as T
        }
        failure.get()?.let { throwable ->
            @Suppress("UNCHECKED_CAST")
            return error(
                "MAIN_THREAD_FAILED",
                "${throwable.javaClass.simpleName}: ${throwable.message}",
            ) as T
        }
        @Suppress("UNCHECKED_CAST")
        return holder.get() ?: (error("MAIN_THREAD_EMPTY", "主线程操作无结果") as T)
    }

    private fun currentActivity(): Activity? {
        val activities = runCatching {
            val threadClass = Class.forName("android.app.ActivityThread", false, classLoader)
            val thread = threadClass.getMethod("currentActivityThread").invoke(null) ?: return null
            val field = threadClass.getDeclaredField("mActivities").apply { isAccessible = true }
            field.get(thread) as? Map<*, *>
        }.getOrNull() ?: return null

        return activities.values.firstNotNullOfOrNull { record ->
            runCatching {
                val target = record ?: return@runCatching null
                val paused = target.javaClass.getDeclaredField("paused").apply { isAccessible = true }
                    .getBoolean(target)
                val stopped = target.javaClass.getDeclaredField("stopped").apply { isAccessible = true }
                    .getBoolean(target)
                if (paused || stopped) return@runCatching null
                val activityField = target.javaClass.getDeclaredField("activity").apply { isAccessible = true }
                activityField.get(target) as? Activity
            }.getOrNull()
        }
    }

    private fun findView(target: JSONObject): View? {
        val root = currentActivity()?.window?.decorView ?: return null
        val text = target.optString("text").takeIf { it.isNotBlank() }
        val id = target.optString("id").takeIf { it.isNotBlank() }
        val index = if (target.has("index")) target.optInt("index", -1) else -1
        if (text == null && id == null && index < 0) return null

        if (index >= 0) {
            val matches = mutableListOf<View>()
            collectViews(root, matches)
            return matches.getOrNull(index)
        }
        return findViewRecursive(root, text, id)
    }

    private fun findViewRecursive(view: View, text: String?, id: String?): View? {
        // 与 dump/collectViews 使用同一可见性条件，避免按 text/id 命中不可见节点后点错。
        if (!view.isShown) return null
        if (text != null && viewText(view).contains(text, ignoreCase = true)) return view
        if (id != null && idMatches(view, id)) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findViewRecursive(view.getChildAt(i), text, id)?.let { return it }
            }
        }
        return null
    }

    private fun collectViews(
        view: View,
        out: MutableList<View>,
        depth: Int = 0,
        maxDepth: Int = 60,
    ) {
        if (depth > maxDepth || !view.isShown) return
        val text = viewText(view)
        val id = viewId(view)
        if (text.isNotBlank() || id.isNotBlank()) {
            out += view
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectViews(view.getChildAt(i), out, depth + 1, maxDepth)
            }
        }
    }

    private fun findScrollable(view: View): View? {
        if (view.canScrollVertically(1) || view.canScrollVertically(-1) ||
            view.canScrollHorizontally(1) || view.canScrollHorizontally(-1)
        ) {
            return view
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findScrollable(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun findMethod(clazz: Class<*>, name: String, argCount: Int): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            val candidates = current.declaredMethods.filter {
                it.name == name && it.parameterCount == argCount
            }
            if (candidates.size == 1) return candidates.first()
            if (candidates.size > 1) {
                throw IllegalArgumentException(
                    "class=${clazz.name}, method=$name 有 ${candidates.size} 个同参数个数的重载"
                )
            }
            current = current.superclass
        }
        return null
    }

    private fun toArgs(args: JSONArray?): Array<Any?> {
        if (args == null || args.length() == 0) return emptyArray()
        return Array(args.length()) { i ->
            when (val value = args.get(i)) {
                is Int -> value
                is Long -> value
                is Double -> value
                is Boolean -> value
                // JSON 的 null 是 JSONObject.NULL 哨兵，直接 toString 会传成字符串 "null"。
                JSONObject.NULL -> null
                else -> value.toString()
            }
        }
    }

    private fun describe(view: View): JSONObject {
        val rect = Rect()
        view.getGlobalVisibleRect(rect)
        return JSONObject()
            .put("text", viewText(view))
            .put("id", viewId(view))
            .put("class", view.javaClass.name)
            .put("bounds", JSONArray(listOf(rect.left, rect.top, rect.right, rect.bottom)))
            .put("clickable", view.isClickable)
            .put("editable", view is EditText)
    }

    private fun describeTarget(target: JSONObject): String = buildString {
        target.optString("text").takeIf { it.isNotBlank() }?.let { append("text=$it ") }
        target.optString("id").takeIf { it.isNotBlank() }?.let { append("id=$it ") }
        if (target.has("index")) append("index=${target.optInt("index")} ")
    }.trim().ifBlank { "target=empty" }

    private fun viewText(view: View): String = when (view) {
        is TextView -> view.text?.toString().orEmpty()
        else -> view.contentDescription?.toString().orEmpty()
    }

    private fun viewId(view: View): String =
        runCatching { view.resources.getResourceName(view.id) }.getOrNull().orEmpty()

    private fun idMatches(view: View, id: String): Boolean {
        val full = viewId(view)
        if (full.isEmpty()) return false
        return full == id || full.endsWith(":id/$id")
    }

    private fun decode(bytes: ByteArray): String {
        val text = bytes.toString(Charsets.UTF_8)
        val looksBinary = text.any { it == '\u0000' } ||
            text.count { it.code < 0x20 && it != '\n' && it != '\r' && it != '\t' } > 0
        return if (looksBinary) {
            android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        } else {
            text
        }
    }

    private fun error(code: String, message: String): JSONObject =
        JSONObject().put("error", JSONObject().put("code", code).put("message", message))
}
