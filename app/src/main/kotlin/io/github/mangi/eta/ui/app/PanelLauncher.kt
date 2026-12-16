package io.github.mangi.eta.ui.app

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import io.github.mangi.eta.R

/**
 * 三个 WebView 壳的统一入口。
 *
 * 面板都要凭证：dsh 是 `?token=`、Magpie 是 `?k=`、Opencode 是一次性 `/auth/connect/<code>`。
 * 优先把完整 URL 直接交给已安装的壳子（Intent extra `url`），让它在内部完成登录并种 Cookie；
 * 没装壳子才回落到系统浏览器。这样三个入口的行为一致，壳子也不用自己去找凭证。
 */
internal object PanelLauncher {

    private data class Shell(
        val packages: List<String>,
        val activityClass: String,
    )

    private val DSH = Shell(
        // debug 构建的 applicationId 多一个 .debug 后缀，类名不变。
        packages = listOf(
            "io.github.landrinkjuice.dshwebview",
            "io.github.landrinkjuice.dshwebview.debug",
        ),
        activityClass = "io.github.landrinkjuice.dshwebview.MainActivity",
    )

    private val OPENCODE = Shell(
        packages = listOf(
            "io.github.landrinkjuice.opencodewebview",
            "io.github.landrinkjuice.opencodewebview.debug",
        ),
        activityClass = "io.github.landrinkjuice.opencodewebview.MainActivity",
    )

    private val MAGPIE = Shell(
        packages = listOf("com.landrinkjuice.magpiepanel"),
        activityClass = "com.landrinkjuice.magpiepanel.MainActivity",
    )

    fun openDash(context: Context, url: String): Boolean = open(context, url, DSH)

    fun openOpenCode(context: Context, url: String): Boolean = open(context, url, OPENCODE)

    fun openMagpie(context: Context, url: String): Boolean = open(context, url, MAGPIE)

    /** 先试壳子，再退回浏览器；两边都打不开时提示一次。 */
    private fun open(context: Context, url: String, shell: Shell): Boolean {
        for (packageName in shell.packages) {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                component = ComponentName(packageName, shell.activityClass)
                putExtra(EXTRA_URL, url)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            try {
                context.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                // 这个包没装，试下一个候选（正式包 / debug 包）。
            } catch (_: SecurityException) {
                // 组件不可导出等异常：当作没装处理，继续回落。
            }
        }
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.provider_i18n_no_browser, Toast.LENGTH_SHORT).show()
            false
        }
    }

    /** 壳子读取的 extra 名；三个壳保持一致。 */
    const val EXTRA_URL = "url"
}
