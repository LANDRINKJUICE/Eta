package io.github.mangi.eta.ui.screens.capabilities

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class CapabilitiesState(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var loaded by mutableStateOf(false)
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    var snapshot by mutableStateOf<CapabilitySnapshot?>(null)
        private set

    init {
        lastSnapshot?.let {
            snapshot = it
            loaded = true
        }
        refresh()
    }

    fun refresh() {
        scope.launch {
            try {
                val next = withContext(Dispatchers.IO) { loadCapabilitySnapshot(context) }
                snapshot = next
                lastSnapshot = next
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

    companion object {
        /**
         * 每次进页面都会新建 state；没有上次快照的话首帧空白、数据到后整页出现，就是「闪跳」。
         * 先画上次的内容，再让 refresh 静默替换。
         */
        @Volatile
        private var lastSnapshot: CapabilitySnapshot? = null
    }
}
