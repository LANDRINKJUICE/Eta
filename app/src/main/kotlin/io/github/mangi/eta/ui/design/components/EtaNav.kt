package io.github.mangi.eta.ui.design.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember

/** 路由键的最小契约：只要求可判等，导航栈按实例去重。 */
@Stable
interface EtaNavKey

/** 可观察的导航栈。直接实现 MutableList，便于现有 push/replace/pop 逻辑零成本迁移。 */
@Stable
class EtaNavBackStack<T : EtaNavKey>(
    vararg initial: T,
) : MutableList<T> by mutableStateListOf(*initial)

@Composable
fun <T : EtaNavKey> rememberEtaNavBackStack(
    vararg initial: T,
): EtaNavBackStack<T> = remember { EtaNavBackStack(*initial) }
