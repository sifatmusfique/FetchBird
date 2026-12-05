package org.fetchbird.android.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.fetchbird.android.R
import org.fetchbird.android.ui.navigation.FetchbirdRoutes
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun FetchbirdMainTopBar(
    activeRoute: String,
    screenTitle: String,
    isOnline: Boolean,
    onOpenBrowser: () -> Unit,
    onOpenBatchImport: () -> Unit,
    onOpenScheduledRules: () -> Unit,
    onOpenAuthVault: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenOnboarding: () -> Unit
) {
    var overflowExpanded by remember { mutableStateOf(false) }

    Surface(
        color = FetchbirdTokens.Background,
        tonalElevation = 0.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .heightIn(min = FetchBirdDimensions.TopBarHeight)
                    .padding(start = FetchBirdSpacing.Lg, end = FetchBirdSpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = FetchBirdSpacing.Sm)
                ) {
                    if (activeRoute == FetchbirdRoutes.DOWNLOADS_HOME) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_fetchbird_brand),
                            contentDescription = stringResource(R.string.app_name),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.app_name),
                            style = FetchbirdType.BrandWordmark,
                            color = FetchbirdTokens.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = screenTitle,
                            style = FetchbirdType.ScreenTitle,
                            color = FetchbirdTokens.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                    }

                    if (!isOnline) {
                        Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                        StatusIndicator(
                            text = stringResource(R.string.status_offline),
                            textColor = FetchbirdTokens.StatusWarning,
                            containerColor = FetchbirdTokens.StatusWarning.copy(alpha = 0.14f),
                            icon = Icons.Outlined.WifiOff
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (activeRoute) {
                        FetchbirdRoutes.DOWNLOADS_HOME -> {
                            IconButton(
                                onClick = onOpenBrowser,
                                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Language,
                                    contentDescription = stringResource(R.string.cd_web_media_browser),
                                    tint = FetchbirdTokens.OnSurfaceVariant,
                                    modifier = Modifier.size(FetchBirdIconSizes.Lg)
                                )
                            }
                        }
                        FetchbirdRoutes.QUEUE_MANAGEMENT -> {
                            IconButton(
                                onClick = onOpenScheduledRules,
                                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Schedule,
                                    contentDescription = stringResource(R.string.cd_scheduled_downloads),
                                    tint = FetchbirdTokens.OnSurfaceVariant,
                                    modifier = Modifier.size(FetchBirdIconSizes.Lg)
                                )
                            }
                        }
                        FetchbirdRoutes.ACTIVITY_HISTORY -> {
                            IconButton(
                                onClick = onOpenDiagnostics,
                                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Terminal,
                                    contentDescription = stringResource(R.string.cd_diagnostic_logs),
                                    tint = FetchbirdTokens.OnSurfaceVariant,
                                    modifier = Modifier.size(FetchBirdIconSizes.Lg)
                                )
                            }
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { overflowExpanded = true },
                            modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = stringResource(R.string.cd_more_options),
                                tint = FetchbirdTokens.OnSurfaceVariant,
                                modifier = Modifier.size(FetchBirdIconSizes.Lg)
                            )
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false },
                            containerColor = FetchbirdTokens.Surface
                        ) {
                            if (activeRoute != FetchbirdRoutes.DOWNLOADS_HOME) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_web_media_browser), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                    leadingIcon = { Icon(Icons.Outlined.Language, contentDescription = null, tint = FetchbirdTokens.Primary) },
                                    onClick = {
                                        overflowExpanded = false
                                        onOpenBrowser()
                                    }
                                )
                            }
                            if (activeRoute == FetchbirdRoutes.DOWNLOADS_HOME) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_batch_import), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, contentDescription = null, tint = FetchbirdTokens.Primary) },
                                    onClick = {
                                        overflowExpanded = false
                                        onOpenBatchImport()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_saved_logins_cookies), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                    leadingIcon = { Icon(Icons.Outlined.Key, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant) },
                                    onClick = {
                                        overflowExpanded = false
                                        onOpenAuthVault()
                                    }
                                )
                            }
                            if (activeRoute != FetchbirdRoutes.ACTIVITY_HISTORY) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_diagnostic_logs), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                    leadingIcon = { Icon(Icons.Outlined.Terminal, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant) },
                                    onClick = {
                                        overflowExpanded = false
                                        onOpenDiagnostics()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_background_permissions), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                leadingIcon = { Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant) },
                                onClick = {
                                    overflowExpanded = false
                                    onOpenOnboarding()
                                }
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f))
        }
    }
}

@Composable
fun FetchbirdStackTopBar(
    title: String,
    onBack: () -> Unit,
    trailing: @Composable (() -> Unit)? = null
) {
    Surface(
        color = FetchbirdTokens.Background,
        tonalElevation = 0.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .heightIn(min = FetchBirdDimensions.TopBarHeight)
                    .padding(start = FetchBirdSpacing.Xs, end = FetchBirdSpacing.Md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = FetchBirdSpacing.Sm)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.cd_navigate_back),
                            tint = FetchbirdTokens.OnSurface
                        )
                    }
                    Spacer(modifier = Modifier.width(FetchBirdSpacing.Xs))
                    Text(
                        text = title,
                        style = FetchbirdType.ScreenTitle,
                        color = FetchbirdTokens.OnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                }
                if (trailing != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
                    ) {
                        trailing()
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f))
        }
    }
}

private data class BottomNavTab(
    val route: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val MainBottomTabs = listOf(
    BottomNavTab(
        route = FetchbirdRoutes.DOWNLOADS_HOME,
        labelRes = R.string.nav_downloads,
        selectedIcon = Icons.Filled.Download,
        unselectedIcon = Icons.Outlined.Download
    ),
    BottomNavTab(
        route = FetchbirdRoutes.QUEUE_MANAGEMENT,
        labelRes = R.string.nav_queue,
        selectedIcon = Icons.AutoMirrored.Filled.FormatListBulleted,
        unselectedIcon = Icons.AutoMirrored.Outlined.FormatListBulleted
    ),
    BottomNavTab(
        route = FetchbirdRoutes.ACTIVITY_HISTORY,
        labelRes = R.string.nav_activity,
        selectedIcon = Icons.Filled.History,
        unselectedIcon = Icons.Outlined.History
    ),
    BottomNavTab(
        route = FetchbirdRoutes.SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings
    )
)

@Composable
fun FetchbirdBottomNavBar(
    currentRoute: String,
    onNavigate: (String) -> Unit
) {
    Column {
        HorizontalDivider(thickness = 1.dp, color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f))
        NavigationBar(
            containerColor = FetchbirdTokens.Surface,
            tonalElevation = 0.dp,
            windowInsets = NavigationBarDefaults.windowInsets
        ) {
            MainBottomTabs.forEach { tab ->
                val selected = currentRoute == tab.route
                val tabLabel = stringResource(tab.labelRes)
                NavigationBarItem(
                    selected = selected,
                    onClick = { onNavigate(tab.route) },
                    icon = {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = tabLabel,
                            modifier = Modifier.size(FetchBirdIconSizes.Lg)
                        )
                    },
                    label = {
                        Text(
                            text = tabLabel,
                            style = FetchbirdType.NavLabel,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    alwaysShowLabel = true,
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = FetchbirdTokens.Primary,
                        selectedTextColor = FetchbirdTokens.Primary,
                        indicatorColor = FetchbirdTokens.PrimaryContainer,
                        unselectedIconColor = FetchbirdTokens.OnSurfaceVariant,
                        unselectedTextColor = FetchbirdTokens.OnSurfaceVariant
                    )
                )
            }
        }
    }
}

@Composable
fun FetchbirdNavigationRail(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    onAddClick: (() -> Unit)? = null
) {
    NavigationRail(
        containerColor = FetchbirdTokens.Surface,
        contentColor = FetchbirdTokens.OnSurface,
        header = if (onAddClick != null) {
            {
                Spacer(modifier = Modifier.height(FetchBirdSpacing.Sm))
                FetchbirdAddFab(onClick = onAddClick)
                Spacer(modifier = Modifier.height(FetchBirdSpacing.Md))
            }
        } else null,
        modifier = Modifier.fillMaxHeight()
    ) {
        Spacer(modifier = Modifier.height(FetchBirdSpacing.Sm))
        MainBottomTabs.forEach { tab ->
            val selected = currentRoute == tab.route
            val tabLabel = stringResource(tab.labelRes)
            NavigationRailItem(
                selected = selected,
                onClick = { onNavigate(tab.route) },
                icon = {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = tabLabel,
                        modifier = Modifier.size(FetchBirdIconSizes.Lg)
                    )
                },
                label = {
                    Text(
                        text = tabLabel,
                        style = FetchbirdType.NavLabel,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                alwaysShowLabel = true,
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = FetchbirdTokens.Primary,
                    selectedTextColor = FetchbirdTokens.Primary,
                    indicatorColor = FetchbirdTokens.PrimaryContainer,
                    unselectedIconColor = FetchbirdTokens.OnSurfaceVariant,
                    unselectedTextColor = FetchbirdTokens.OnSurfaceVariant
                )
            )
        }
    }
}

@Composable
fun FetchbirdAddFab(onClick: () -> Unit) {
    FloatingActionButton(
        onClick = onClick,
        shape = FetchBirdShapes.Card,
        containerColor = FetchbirdTokens.Primary,
        contentColor = FetchbirdTokens.OnPrimary,
        elevation = FloatingActionButtonDefaults.elevation(
            defaultElevation = 2.dp,
            pressedElevation = 4.dp
        ),
        modifier = Modifier.size(56.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = stringResource(R.string.cd_add_download),
            modifier = Modifier.size(FetchBirdIconSizes.Lg)
        )
    }
}

@Composable
fun CompactIconAction(
    onClick: () -> Unit,
    contentDescription: String?,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    iconSize: Dp = 18.dp,
    shape: Shape = CircleShape,
    containerColor: Color = FetchbirdTokens.SurfaceContainer
) {
    Box(
        modifier = modifier
            .defaultMinSize(
                minWidth = FetchBirdDimensions.MinTouchTarget,
                minHeight = FetchBirdDimensions.MinTouchTarget
            )
            .clip(FetchBirdShapes.Button)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(shape)
                .background(containerColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
fun StatusBadge(
    text: String,
    textColor: Color,
    containerColor: Color
) {
    Box(
        modifier = Modifier
            .clip(FetchBirdShapes.Badge)
            .background(containerColor)
            .padding(horizontal = FetchBirdSpacing.Sm, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = FetchbirdType.Supporting,
            color = textColor,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SpeedSparklineCanvas(
    samples: List<Long>,
    modifier: Modifier = Modifier,
    lineColor: Color = FetchbirdTokens.SkyAccent,
    fillTopColor: Color = FetchbirdTokens.SkyAccent.copy(alpha = 0.35f)
) {
    val dotColor = FetchbirdTokens.Primary
    val linePath = remember { Path() }
    val fillPath = remember { Path() }
    val fillBrush = remember(fillTopColor) { Brush.verticalGradient(listOf(fillTopColor, Color.Transparent)) }
    Canvas(modifier = modifier) {
        val count = samples.size
        val w = size.width
        val h = size.height
        var maxVal = 1L
        for (i in 0 until count) {
            val v = samples[i]
            if (v > maxVal) maxVal = v
        }
        val maxF = maxVal.toFloat()

        linePath.reset()
        fillPath.reset()
        if (count == 0) {
            val y = h - (h * 0.05f)
            linePath.moveTo(0f, y)
            linePath.lineTo(w, y)
            fillPath.moveTo(0f, h)
            fillPath.lineTo(0f, y)
            fillPath.lineTo(w, y)
        } else if (count == 1) {
            val y = h - ((samples[0].toFloat() / maxF) * (h * 0.85f)) - (h * 0.05f)
            linePath.moveTo(0f, y)
            linePath.lineTo(w, y)
            fillPath.moveTo(0f, h)
            fillPath.lineTo(0f, y)
            fillPath.lineTo(w, y)
        } else {
            val stepX = w / (count - 1)
            for (idx in 0 until count) {
                val x = idx * stepX
                val y = h - ((samples[idx].toFloat() / maxF) * (h * 0.85f)) - (h * 0.05f)
                if (idx == 0) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, h)
                    fillPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
        }
        fillPath.lineTo(w, h)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = fillBrush
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        val lastSample = if (count > 0) samples[count - 1].toFloat() else 0f
        val lastY = h - ((lastSample / maxF) * (h * 0.85f)) - (h * 0.05f)
        drawCircle(color = dotColor, radius = 3.5.dp.toPx(), center = Offset(w, lastY))
    }
}

@Composable
fun ChunkMonitorStrip(
    progressFraction: Float,
    isActive: Boolean,
    segmentCount: Int = 12,
    modifier: Modifier = Modifier
) {
    val filledCount = (progressFraction * segmentCount).toInt().coerceIn(0, segmentCount)
    val tealColor = FetchbirdTokens.TealBase
    val skyColor = FetchbirdTokens.SkyAccent
    val idleColor = FetchbirdTokens.SurfaceContainerHigh
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(FetchbirdTokens.SurfaceContainerLowest)
            .padding(2.dp)
    ) {
        val gapPx = 3.dp.toPx()
        val totalGap = gapPx * (segmentCount - 1).coerceAtLeast(0)
        val segW = ((size.width - totalGap) / segmentCount).coerceAtLeast(1f)
        val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        for (i in 0 until segmentCount) {
            val color = when {
                i < filledCount - 1 -> tealColor
                i == filledCount - 1 || (isActive && i == filledCount) -> skyColor
                else -> idleColor
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x = i * (segW + gapPx), y = 0f),
                size = Size(width = segW, height = size.height),
                cornerRadius = radius
            )
        }
    }
}

@Composable
fun FetchbirdToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    leadingIcon: ImageVector? = null,
    leadingTint: Color = FetchbirdTokens.Primary
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(FetchBirdShapes.Button)
            .background(FetchbirdTokens.Surface)
            .border(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f), FetchBirdShapes.Button)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = FetchBirdSpacing.Md, vertical = FetchBirdSpacing.Md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(FetchBirdShapes.Chip)
                        .background(FetchbirdTokens.SurfaceContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = leadingTint,
                        modifier = Modifier.size(FetchBirdIconSizes.Sm)
                    )
                }
                Spacer(modifier = Modifier.width(FetchBirdSpacing.Md))
            }
            Column {
                Text(text = title, style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                Text(text = subtitle, style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = FetchbirdTokens.OnPrimary,
                checkedTrackColor = FetchbirdTokens.Primary,
                uncheckedThumbColor = FetchbirdTokens.OnSurfaceVariant,
                uncheckedTrackColor = FetchbirdTokens.SurfaceContainerHigh
            )
        )
    }
}
