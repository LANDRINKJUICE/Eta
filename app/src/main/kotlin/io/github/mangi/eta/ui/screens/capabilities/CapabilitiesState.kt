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
        refresh()
    }

    fun refresh() {
        scope.launch {
            try {
                snapshot = withContext(Dispatchers.IO) { loadCapabilitySnapshot(context) }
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
}
