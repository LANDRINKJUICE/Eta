package io.github.mangi.eta.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.components.EtaAvatarPalette
import io.github.mangi.eta.ui.design.components.EtaText

/** 角色在对话与列表中的身份信息；头像路径为空时用名字生成字标头像。 */
@Immutable
internal data class RoleplayChatUi(
    val characterName: String,
    val avatarPath: String?,
    val userName: String,
)

/** 当前对话绑定的角色；普通 Agent 对话为 null，消息与空态据此切换为角色样式。 */
internal val LocalRoleplayChat = staticCompositionLocalOf<RoleplayChatUi?> { null }

private object CharacterImageCache {
    private val cache = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    fun peek(path: String, maxPx: Int): ImageBitmap? = cache.get(key(path, maxPx))

    suspend fun load(path: String, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        cache.get(key(path, maxPx))?.let { return@withContext it }
        val file = File(path)
        if (!file.isFile) return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@withContext null
        bitmap.asImageBitmap().also { cache.put(key(path, maxPx), it) }
    }

    private fun key(path: String, maxPx: Int) = "$path#${File(path).lastModified()}#$maxPx"
}

/** 按显示尺寸异步解码角色图片；缓存命中时首帧即有图，不闪字标占位。 */
@Composable
internal fun rememberCharacterImage(path: String?, displaySize: Dp): ImageBitmap? {
    val maxPx = with(LocalDensity.current) { displaySize.roundToPx() }.coerceIn(32, 1024)
    val image by produceState(initialValue = path?.let { CharacterImageCache.peek(it, maxPx) }, path, maxPx) {
        value = path?.let { CharacterImageCache.load(it, maxPx) }
    }
    return image
}

@Composable
internal fun CharacterAvatar(
    name: String,
    avatarPath: String?,
    size: Dp,
    shape: Shape,
    modifier: Modifier = Modifier,
    borderWidth: Dp = EtaDimens.zero,
    borderColor: Color = Color.Unspecified,
    image: ImageBitmap? = rememberCharacterImage(avatarPath, size),
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .then(
                if (borderWidth > EtaDimens.zero && borderColor != Color.Unspecified) {
                    Modifier.border(borderWidth, borderColor, shape)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            CharacterMonogram(name = name, size = size, modifier = Modifier.matchParentSize())
        }
    }
}

@Composable
internal fun CharacterMonogram(name: String, size: Dp, modifier: Modifier = Modifier.size(size)) {
    // 字标渐变由名字哈希出两个 HSV 色，算一次就能复用：列表滚动时每个头像都重算一遍是白给的分配。
    val gradient = remember(name) { Brush.linearGradient(monogramGradient(name)) }
    Box(
        modifier = modifier.background(gradient),
        contentAlignment = Alignment.Center,
    ) {
        EtaText(
            text = name.trim().firstOrNull()?.uppercase() ?: "?",
            style = Eta.typography.body1Strong,
            color = Eta.colors.primaryForeground,
        )
    }
}

internal fun monogramGradient(name: String): List<Color> = EtaAvatarPalette.gradient(name)
