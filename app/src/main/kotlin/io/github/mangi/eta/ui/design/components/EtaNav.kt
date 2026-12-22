package io.github.mangi.eta.ui.design.components

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import top.yukonga.miuix.kmp.nav.core.NavKey

/** 路由键：直接实现 miuix-nav 的 NavKey，导航交给 miuix 的 NavDisplay（KSU 同款）。 */
interface EtaNavKey : NavKey

/** 导航栈：miuix-nav 的 NavBackStack 就是 SnapshotStateList<NavKey>，这里保持泛型别名。 */
typealias EtaNavBackStack<T> = SnapshotStateList<T>

@Composable
inline fun <reified T : EtaNavKey> rememberEtaNavBackStack(
    vararg initial: T,
): EtaNavBackStack<T> {
    val json = remember { Json { ignoreUnknownKeys = true } }
    val saver = remember {
        listSaver<EtaNavBackStack<T>, String>(
            save = { stack -> stack.map { json.encodeToString(serializer<T>(), it) } },
            restore = { saved ->
                val restored = saved.mapNotNull { raw ->
                    runCatching { json.decodeFromString(serializer<T>(), raw) }
                        .onFailure { error ->
                            Log.w("EtaNav", "restore route failed, drop: $raw", error)
                        }
                        .getOrNull()
                }
                mutableStateListOf<T>().apply { addAll(restored.ifEmpty { initial.toList() }) }
            },
        )
    }
    return rememberSaveable(saver = saver) { mutableStateListOf(*initial) }
}
