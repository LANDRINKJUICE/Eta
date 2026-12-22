package io.github.mangi.eta.ui.screens.characters

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.abs
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.roleplay.CharacterMacros
import io.github.mangi.eta.agent.roleplay.CharacterProfile
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.CharacterAvatar
import io.github.mangi.eta.ui.components.rememberCharacterImage
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBadge
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import kotlinx.coroutines.launch

private val HeroAvatarWidth = EtaDimens.dropdownValueMaxWidth + EtaSpacing.s
private val HeroAvatarHeight = EtaDimens.textAreaMaxHeight + EtaSpacing.xl
private val HeroBlurRadius = EtaSpacing.xxxl + EtaSpacing.xxxl
private val AvatarChangeVisualSize = EtaDimens.iconSmallButton + EtaDimens.iconSmallButton

/**
 * 角色详情主视觉：头像本身放大模糊作为氛围底色并渐隐到页面背景，前景是竖版头像与名字。
 * 模糊只作用在一张已降采样的图上，绘制成本固定，不随页面内容变化。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CharacterHero(
    profile: CharacterProfile,
    busy: Boolean,
    onChangeAvatar: () -> Unit,
    onToggleFavorite: () -> Unit,
    onStart: () -> Unit,
    onReadDescription: () -> Unit,
    userName: String,
) {
    val card = profile.card
    val description = remember(card, userName) { CharacterMacros.expand(card.description, card, userName) }
    val colors = Eta.colors
    val isDark = colors.isDark
    val image = rememberCharacterImage(profile.avatarPath, HeroAvatarHeight)
    val glowColor = Eta.colors.brandCompound
    // 融底渐变只随底色变化：记住它，避免每次重组都为这张大图重新建一份渐变。
    val fadeToBackground = remember(colors.background) {
        Brush.verticalGradient(
            0f to colors.background,
            0.20f to colors.background.copy(alpha = 0f),
            0.68f to colors.background.copy(alpha = 0.25f),
            1f to colors.background,
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds()
            .then(
                if (image == null) {
                    Modifier.drawBehind {
                        val centerY = EtaSpacing.m.toPx() + HeroAvatarHeight.toPx() * 0.5f
                        val radius = minOf(size.width * 0.52f, (size.height - centerY).coerceAtLeast(1f))
                        drawRect(
                            brush = Brush.radialGradient(
                                0f to glowColor.copy(alpha = if (isDark) 0.20f else 0.13f),
                                0.55f to glowColor.copy(alpha = if (isDark) 0.06f else 0.04f),
                                1f to Color.Transparent,
                                center = Offset(size.width * 0.5f, centerY),
                                radius = radius,
                            ),
                        )
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to colors.background,
                                0.22f to Color.Transparent,
                            ),
                        )
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        if (image != null) {
            CharacterAvatar(
                name = card.name,
                avatarPath = profile.avatarPath,
                size = HeroAvatarHeight,
                shape = RectangleShape,
                image = image,
                modifier = Modifier
                    .matchParentSize()
                    .blur(HeroBlurRadius)
                    .alpha(0.36f),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        // 上下两端都融回页面底色：顶部不在顶栏下切出硬边，底部自然接到下方分组。
                        fadeToBackground,
                    ),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CharacterCardPadding)
                .padding(top = EtaSpacing.m, bottom = EtaSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box {
                CharacterAvatar(
                    name = card.name,
                    avatarPath = profile.avatarPath,
                    size = HeroAvatarHeight,
                    shape = RectangleShape,
                    image = image,
                    modifier = Modifier
                        .width(HeroAvatarWidth)
                        .height(HeroAvatarHeight)
                        .clip(CharacterPortraitCorner),
                )
                // 48dp 热区里居中放视觉按钮，外扩半个尺寸差抵消内缩，视觉位置与原来一致。
                val avatarChangeOffset = EtaSpacing.xs + (EtaDimens.touchTarget - AvatarChangeVisualSize) / 2
                val avatarChangeInteraction = remember { MutableInteractionSource() }
                val avatarChangePressed by avatarChangeInteraction.collectIsPressedAsState()
                val avatarChangeScale = rememberEtaPressScale(avatarChangePressed, enabled = !busy)
                val avatarChangeBg = rememberEtaPressedColor(
                    pressed = avatarChangePressed,
                    resting = colors.card,
                    pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
                    enabled = !busy,
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = avatarChangeOffset, y = avatarChangeOffset)
                        .size(EtaDimens.touchTarget)
                        .clickable(
                            interactionSource = avatarChangeInteraction,
                            indication = null,
                            enabled = !busy,
                            onClick = onChangeAvatar,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(AvatarChangeVisualSize)
                            // 缩放放在内层视觉按钮：外层 48dp 热区不跟着缩。
                            .graphicsLayer { scaleX = avatarChangeScale; scaleY = avatarChangeScale }
                            .background(avatarChangeBg, EtaShapes.large)
                            .border(EtaDimens.border, colors.border.copy(alpha = 0.5f), EtaShapes.large),
                        contentAlignment = Alignment.Center,
                    ) {
                        EtaIcon(
                            icon = Icons.Rounded.PhotoCamera,
                            contentDescription = stringResource(R.string.character_action_change_avatar),
                            size = EtaDimens.iconSmallButton,
                            tint = colors.foreground,
                        )
                    }
                }
            }
            Spacer(Modifier.height(EtaSpacing.xl))
            Row(verticalAlignment = Alignment.CenterVertically) {
                EtaText(
                    text = card.name,
                    style = Eta.typography.title2.copy(textAlign = TextAlign.Center),
                    color = colors.foreground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                EtaIconButton(
                    icon = if (card.favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = stringResource(
                        if (card.favorite) R.string.character_action_unfavorite else R.string.character_action_favorite,
                    ),
                    onClick = onToggleFavorite,
                    enabled = !busy,
                )
            }
            val creatorByline = card.creator.takeIf(String::isNotBlank)?.let {
                stringResource(R.string.character_detail_creator_byline, it)
            }
            val byline = listOfNotNull(
                creatorByline,
                card.version.takeIf(String::isNotBlank)?.let { "v$it" },
            ).joinToString(" · ")
            if (byline.isNotEmpty()) {
                EtaText(
                    text = byline,
                    style = Eta.typography.caption1,
                    color = colors.mutedForeground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (card.tags.isNotEmpty()) {
                Spacer(Modifier.height(EtaSpacing.m))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(EtaSpacing.sm, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(EtaSpacing.sm),
                    maxLines = 2,
                ) {
                    card.tags.forEach { tag ->
                        EtaBadge(text = tag)
                    }
                }
            }
            if (description.isNotBlank()) {
                Spacer(Modifier.height(EtaSpacing.l))
                EtaText(
                    text = description,
                    style = Eta.typography.body1,
                    color = colors.foreground.copy(alpha = 0.86f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .sizeIn(minWidth = EtaDimens.touchTarget, minHeight = EtaDimens.touchTarget)
                        .clip(EtaShapes.xlarge)
                        .clickable(onClick = onReadDescription)
                        .padding(horizontal = EtaSpacing.s, vertical = EtaSpacing.xs),
                )
            }
            Spacer(Modifier.height(EtaSpacing.xl))
            EtaButton(
                text = stringResource(R.string.character_action_start_chat),
                enabled = !busy,
                onClick = onStart,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 开场白横向翻页：每张卡完整预览一段开场，当前页即选中的开场白，免去单选列表的二次确认。
 * 卡片定高并截断，全文通过“阅读全文”弹窗查看，翻页时高度不跳动。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GreetingPager(
    greetings: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onRead: (Int) -> Unit,
) {
    val colors = Eta.colors
    val pagerState = rememberPagerState(initialPage = selected.coerceIn(0, greetings.lastIndex)) { greetings.size }
    // 全屏侧滑返回启用时，HorizontalPager 不能抢同一条横向手势。
    val pagerScrollEnabled = !LocalAppearanceSettings.current.swipeDismissEnabled
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect(onSelect)
    }
    Column(modifier = Modifier.padding(bottom = EtaSpacing.l)) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = pagerScrollEnabled,
            contentPadding = PaddingValues(horizontal = CharacterCardPadding),
            pageSpacing = EtaSpacing.m,
        ) { page ->
            val text = greetings[page]
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val pressScale = rememberEtaPressScale(pressed, enabled = text.isNotBlank())
            val pressedColor = rememberEtaPressedColor(
                pressed = pressed,
                resting = Color.Transparent,
                pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
                enabled = text.isNotBlank(),
            )
            EtaCard(modifier = Modifier.fillMaxWidth().height(GreetingCardHeight)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            enabled = text.isNotBlank(),
                            onClick = { onRead(page) },
                        )
                        .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                        .background(pressedColor)
                        .padding(EtaSpacing.l),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EtaText(
                            text = greetingTitle(page),
                            style = Eta.typography.caption1Strong,
                            color = colors.brandForeground,
                            modifier = Modifier.weight(1f),
                        )
                        if (greetings.size > 1) {
                            val selectedPage = page == pagerState.settledPage
                            Box(
                                modifier = Modifier
                                    .size(EtaDimens.iconSmallButton)
                                    .background(if (selectedPage) colors.brandCompound else Color.Transparent, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selectedPage) {
                                    EtaIcon(
                                        icon = Icons.Rounded.Check,
                                        contentDescription = stringResource(R.string.character_greeting_selected),
                                        size = EtaDimens.checkboxGlyph,
                                        tint = colors.onCompound,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(EtaSpacing.s))
                    EtaText(
                        text = text.ifBlank { stringResource(R.string.character_greeting_empty) },
                        style = Eta.typography.body1,
                        color = if (text.isBlank()) colors.mutedForeground else colors.foreground,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (text.isNotBlank()) {
                        EtaText(
                            text = stringResource(R.string.character_greeting_read_full),
                            style = Eta.typography.caption1Strong,
                            color = colors.brandForeground,
                        )
                    }
                }
            }
        }
        if (greetings.size > 1) {
            val scope = rememberCoroutineScope()
            PagerDots(
                count = greetings.size,
                current = pagerState.currentPage,
                onSelect = { page -> scope.launch { pagerState.animateScrollToPage(page) } },
            )
        }
    }
}

@Composable
private fun PagerDots(count: Int, current: Int, onSelect: (Int) -> Unit) {
    val colors = Eta.colors
    val visibleCount = count.coerceAtMost(MaxDots)
    // 48dp 热区由整行提供，点击落到最近的指示点；这样圆点间距不变，热区也不会互相盖住。
    val dotCenters = remember(visibleCount) { mutableStateListOf<Float>() }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressedColor = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    val description = stringResource(R.string.character_greeting_numbered, current + 1)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = EtaDimens.touchTarget)
            .padding(top = EtaSpacing.s),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .semantics {
                    role = Role.Button
                    contentDescription = description
                    onClick {
                        onSelect((current + 1) % visibleCount)
                        true
                    }
                }
                .pointerInput(visibleCount) {
                    detectTapGestures(
                        onPress = { offset ->
                            val press = PressInteraction.Press(offset)
                            interaction.emit(press)
                            val consumed = tryAwaitRelease()
                            interaction.emit(
                                if (consumed) PressInteraction.Release(press) else PressInteraction.Cancel(press),
                            )
                        },
                        onTap = { offset ->
                            val nearest = dotCenters.withIndex()
                                .minByOrNull { (_, centerX) -> abs(centerX - offset.x) }
                                ?.index
                            if (nearest != null) onSelect(nearest)
                        },
                    )
                }
                .background(pressedColor),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.sm, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(visibleCount) { index ->
                val active = index == current.coerceAtMost(MaxDots - 1)
                Box(
                    modifier = Modifier
                        .onGloballyPositioned { coords ->
                            if (coords.isAttached) {
                                val centerX = coords.boundsInParent().center.x
                                while (dotCenters.size <= index) dotCenters.add(0f)
                                dotCenters[index] = centerX
                            }
                        }
                        .height(EtaDimens.progressTrackHeight)
                        .width(if (active) EtaDimens.iconSmall else EtaDimens.progressTrackHeight)
                        .background(
                            if (active) colors.brandCompound else colors.mutedForeground.copy(alpha = 0.3f),
                            CircleShape,
                        ),
                )
            }
        }
    }
}

private val GreetingCardHeight = EtaDimens.textAreaMaxHeight + EtaSpacing.m
private const val MaxDots = 9
