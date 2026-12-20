package io.github.mangi.eta.ui.design.components

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer

/** 路由键的最小契约：只要求可判等，导航栈按实例去重。 */
@Stable
interface EtaNavKey

/** 可观察的导航栈。直接实现 MutableList，便于现有 push/replace/pop 逻辑零成本迁移。 */
@Stable
class EtaNavBackStack<T : EtaNavKey>(
    vararg initial: T,
) : MutableList<T> by mutableStateListOf(*initial)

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
                EtaNavBackStack(*(restored.ifEmpty { initial.toList() }).toTypedArray())
            },
        )
    }
    return rememberSaveable(saver = saver) { EtaNavBackStack(*initial) }
}
