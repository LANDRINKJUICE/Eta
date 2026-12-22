package io.github.mangi.eta.ui.screens.characters

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.roleplay.CharacterProfile
import io.github.mangi.eta.ui.components.CharacterAvatar
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor

/** 角色卡竖版比例与原版角色卡图一致（2:3），裁剪时保留人物上半身。 */
internal const val CharacterPortraitAspect = 2f / 3f
internal val CharacterPortraitCorner = EtaShapes.xlarge
private val FavoriteOverlaySize = EtaDimens.emptyIconGlyph

@Composable
internal fun CharacterFavoriteColor(): Color = Eta.colors.brandForeground

/**
 * 角色库卡片：整张图铺满，底部渐暗承载名字与标签，避免图文分栏显得像设置项。
 * 收藏星标悬浮在右上角，点击不进入详情。
 */
@Composable
internal fun CharacterPortraitCard(
    profile: CharacterProfile,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val card = profile.card
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val favoriteInteraction = remember { MutableInteractionSource() }
    val favoritePressed by favoriteInteraction.collectIsPressedAsState()
    val favoriteScale = rememberEtaPressScale(favoritePressed)
    val favoritePressedColor = rememberEtaPressedColor(
        pressed = favoritePressed,
        resting = Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    // 底部渐暗只依赖图底色：角色库是长列表，逐卡片重组重算渐变没有意义。
    val imageScrimGradient = remember(colors.imageScrim) {
        Brush.verticalGradient(
            0.45f to Color.Transparent,
            1f to colors.imageScrim.copy(alpha = 0.62f),
        )
    }
    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(CharacterPortraitAspect)
            .clip(CharacterPortraitCorner)
            .background(colors.card)
            .graphicsLayer { alpha = if (pressed) 0.94f else 1f }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        CharacterAvatar(
            name = card.name,
            avatarPath = profile.avatarPath,
            size = maxWidth.coerceAtLeast(maxHeight),
            shape = RectangleShape,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    imageScrimGradient,
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(EtaSpacing.sm)
                // 48dp 只做热区；缩放留在内层视觉上，边缘点击才不会落空。
                .size(EtaDimens.touchTarget)
                .clickable(
                    interactionSource = favoriteInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = onToggleFavorite,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(FavoriteOverlaySize)
                    .graphicsLayer { scaleX = favoriteScale; scaleY = favoriteScale }
                    .clip(CircleShape)
                    .background(favoritePressedColor),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(EtaDimens.icon)
                        .background(colors.imageScrim.copy(alpha = 0.28f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaIcon(
                        icon = if (card.favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = stringResource(
                            if (card.favorite) R.string.character_action_unfavorite else R.string.character_action_favorite,
                        ),
                        size = EtaDimens.iconSmall,
                        tint = if (card.favorite) CharacterFavoriteColor() else colors.imageOnSurface,
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.m),
            verticalArrangement = Arrangement.spacedBy(EtaSpacing.xs),
        ) {
            EtaText(
                text = card.name,
                style = Eta.typography.body1Strong,
                color = colors.imageOnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (card.tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xs)) {
                    card.tags.take(2).forEach { tag -> PortraitTag(tag) }
                }
            }
        }
    }
}

@Composable
private fun PortraitTag(text: String) {
        EtaText(
            text = text,
            style = Eta.typography.caption2,
            color = Eta.colors.imageOnSurfaceMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(EtaShapes.full)
            .background(Eta.colors.imageOnSurfaceMuted.copy(alpha = 0.18f))
            .padding(horizontal = EtaSpacing.s, vertical = EtaSpacing.xxs),
    )
}

/**
 * 网格末尾的新建卡：与角色卡同尺寸的描边占位，上半区新建、下方导入两个入口，
 * 视觉上弱于真实角色，不抢主内容。
 */
@Composable
internal fun CharacterAddTile(
    enabled: Boolean,
    onCreate: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Eta.colors
    val createInteraction = remember { MutableInteractionSource() }
    val createPressed by createInteraction.collectIsPressedAsState()
    val createScale = rememberEtaPressScale(createPressed, enabled)
    val createBg = rememberEtaPressedColor(
        pressed = createPressed,
        resting = Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = enabled,
    )
    val importInteraction = remember { MutableInteractionSource() }
    val importPressed by importInteraction.collectIsPressedAsState()
    val importScale = rememberEtaPressScale(importPressed, enabled)
    val importBg = rememberEtaPressedColor(
        pressed = importPressed,
        resting = Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = enabled,
    )
    Column(
        modifier = modifier
            .aspectRatio(CharacterPortraitAspect)
            .clip(CharacterPortraitCorner)
            .background(colors.muted)
            .border(EtaDimens.border, colors.border.copy(alpha = 0.5f), CharacterPortraitCorner),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(createBg)
                .clickable(
                    interactionSource = createInteraction,
                    indication = null,
                    enabled = enabled,
                    onClick = onCreate,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // 缩放放在内层视觉节点：外层 clickable 的命中区不跟着缩。
            Column(
                modifier = Modifier.graphicsLayer { scaleX = createScale; scaleY = createScale },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(EtaDimens.touchTarget)
                        .background(colors.primarySubtle, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaIcon(
                        icon = Icons.Rounded.Add,
                        contentDescription = null,
                        size = EtaDimens.emptyIconGlyph,
                        tint = colors.brandForeground,
                    )
                }
                Spacer(Modifier.height(EtaSpacing.m))
                EtaText(
                    text = stringResource(R.string.character_action_new),
                    style = Eta.typography.body1Strong,
                    color = colors.foreground,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(EtaDimens.border)
                .background(colors.border.copy(alpha = 0.4f)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(importBg)
                .clickable(
                    interactionSource = importInteraction,
                    indication = null,
                    enabled = enabled,
                    onClick = onImport,
                )
                .padding(vertical = EtaSpacing.m),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.graphicsLayer { scaleX = importScale; scaleY = importScale },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EtaIcon(
                    icon = Icons.Rounded.FileUpload,
                    contentDescription = null,
                    size = EtaDimens.iconSmall,
                    tint = colors.mutedForeground,
                )
                Spacer(Modifier.width(EtaSpacing.xs))
                EtaText(
                    text = stringResource(R.string.character_action_import_card),
                    style = Eta.typography.caption1,
                    color = colors.mutedForeground,
                )
            }
        }
    }
}
