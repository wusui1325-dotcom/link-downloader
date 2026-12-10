package com.videodl.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ScreenSize { Compact, Medium, Expanded }

data class AdaptiveMetrics(
    val size: ScreenSize,
    val widthDp: Dp,
    val heightDp: Dp,
) {
    val isTablet: Boolean get() = size != ScreenSize.Compact
    val isExpanded: Boolean get() = size == ScreenSize.Expanded
    val isLandscape: Boolean get() = widthDp > heightDp

    /** Number of columns for card grids (Results, Tasks, History) based on available width. */
    fun gridColumns(paneWidth: Dp = widthDp): Int = when {
        paneWidth >= 1080.dp -> 3
        paneWidth >= 640.dp -> 2
        else -> 1
    }

    val sidebarWidth: Dp get() = if (widthDp >= 1120.dp) 292.dp else 264.dp
    val composerMaxWidth: Dp get() = if (isTablet) 780.dp else Dp.Unspecified
    val dialogMaxWidth: Dp get() = if (isTablet) 580.dp else Dp.Unspecified
    val horizontalPad: Dp get() = when (size) {
        ScreenSize.Compact -> 10.dp
        ScreenSize.Medium -> 16.dp
        ScreenSize.Expanded -> 22.dp
    }
}

val LocalAdaptive = staticCompositionLocalOf { AdaptiveMetrics(ScreenSize.Compact, 390.dp, 844.dp) }

/** Measures the root viewport dynamically (supports tablets, foldables, split-screen, and rotation). */
@Composable
fun ProvideAdaptive(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sz = when {
            maxWidth >= 840.dp -> ScreenSize.Expanded
            maxWidth >= 600.dp -> ScreenSize.Medium
            else -> ScreenSize.Compact
        }
        CompositionLocalProvider(
            LocalAdaptive provides AdaptiveMetrics(sz, maxWidth, maxHeight),
            content = content,
        )
    }
}

/** Compact navigation rail used on medium tablets or when the expanded sidebar is collapsed. */
@Composable
fun TabletNavRail(
    vm: MainViewModel,
    page: String,
    onNavigate: (String) -> Unit,
    onNew: () -> Unit,
    onExpandSidebar: () -> Unit,
) {
    val active = vm.tasks.count { it.active } + PanEngine.activeCount
    Column(
        Modifier
            .width(72.dp)
            .fillMaxHeight()
            .background(P.sidebar)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RoundIcon(LineIcons.Sidebar, onExpandSidebar, size = 42.dp, iconSize = 21.dp, tint = P.text)
        Spacer(Modifier.height(6.dp))
        RoundIcon(LineIcons.Plus, onNew, style = "primary", size = 42.dp, iconSize = 20.dp)
        Spacer(Modifier.height(14.dp))
        RailItem(LineIcons.Home, S("nav_home"), page == "home") { onNavigate("home") }
        RailItem(LineIcons.Download, S("nav_downloads"), page == "tasks", badge = if (active > 0) "$active" else "") {
            onNavigate("tasks")
        }
        RailItem(LineIcons.Clock, S("nav_history"), page == "history") {
            vm.showSection(-1)
            onNavigate("history")
        }
        RailItem(LineIcons.Search, S("nav_search"), page == "search") { onNavigate("search") }
        Spacer(Modifier.weight(1f))
        RailItem(LineIcons.Settings, S("nav_settings"), page == "settings") { onNavigate("settings") }
        Spacer(Modifier.height(8.dp))
        val b = vm.bili
        Box(Modifier.clip(CircleShape).clickable { onNavigate("settings") }) {
            Avatar(if (b?.loggedIn == true) b.name else vm.nickname, 38.dp, image = vm.avatar)
        }
    }
}

@Composable
private fun RailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    badge: String = "",
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val bgColor by animateColorAsState(if (selected) P.selected else Color.Transparent, tween(180), label = "railBg")
    val iconColor by animateColorAsState(if (selected) P.text else P.text2, tween(180), label = "railIcon")
    Column(
        Modifier
            .pressScale(interaction, pressedScale = 0.94f)
            .padding(vertical = 3.dp)
            .width(60.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            LIcon(icon, iconColor, 20.dp)
            if (badge.isNotEmpty()) {
                Text(
                    badge,
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 8.dp, y = (-4).dp)
                        .clip(CircleShape)
                        .background(P.brand)
                        .widthIn(min = 15.dp)
                        .padding(horizontal = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            fontSize = 10.sp,
            color = if (selected) P.text else P.text3,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
