package io.github.mangi.eta.ui.screens.providers

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Language
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import io.github.mangi.eta.data.model.CustomProviderSetting
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.ui.components.providerBrandLogoRes as sharedProviderBrandLogoRes
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBadge
import io.github.mangi.eta.ui.design.components.EtaBadgeVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaSectionHeader

@Composable
internal fun ProviderSection(
    title: String?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier) {
        if (title != null) {
            EtaSectionHeader(text = title)
        }
        EtaCard(
            modifier = Modifier
                .padding(horizontal = EtaDimens.pageHorizontalPadding)
                .padding(bottom = EtaSpacing.m),
            content = content,
        )
    }
}

/** 厂商品牌原色图标；资源已经包含适合圆形裁剪的背景与安全区。 */
@Composable
internal fun ProviderBrandIcon(
    sourceType: String,
    modifier: Modifier = Modifier,
) {
    val logo = providerBrandLogoRes(sourceType) ?: return
    ProviderBrandImage(logo = logo, modifier = modifier)
}

@Composable
private fun ProviderBrandImage(
    @DrawableRes logo: Int,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(logo),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier
            .padding(end = EtaSpacing.s)
            .size(EtaSpacing.xxl)
            .clip(EtaShapes.full),
    )
}

@DrawableRes
internal fun providerBrandLogoRes(provider: ProviderSetting): Int? =
    sharedProviderBrandLogoRes(provider)

@DrawableRes
internal fun providerBrandLogoRes(sourceType: String): Int? =
    sharedProviderBrandLogoRes(sourceType)

/** 已知厂商使用品牌图标，未知来源继续按协议类型使用通用图标。 */
@Composable
internal fun ProviderIcon(
    provider: ProviderSetting,
    modifier: Modifier = Modifier,
) {
    val logo = providerBrandLogoRes(provider)
    if (logo != null) {
        ProviderBrandImage(logo = logo, modifier = modifier)
        return
    }

    val icon = when (provider) {
        is CustomProviderSetting -> Icons.Rounded.Dns
        else -> Icons.Rounded.Language
    }
    Box(
        modifier = modifier
            .padding(end = EtaSpacing.s)
            .size(EtaSpacing.xxl),
        contentAlignment = Alignment.Center,
    ) {
        EtaIcon(
            icon = icon,
            tint = Eta.colors.brandForeground,
            size = EtaDimens.icon,
        )
    }
}

internal enum class TagChipTone { Normal, Emphasized }

/** 小胶囊标签，用于能力标签与状态标记。 */
@Composable
internal fun TagChip(
    text: String,
    tone: TagChipTone = TagChipTone.Normal,
) {
    EtaBadge(
        text = text,
        variant = when (tone) {
            TagChipTone.Normal -> EtaBadgeVariant.Secondary
            TagChipTone.Emphasized -> EtaBadgeVariant.Default
        },
    )
}
