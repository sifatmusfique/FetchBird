package org.fetchbird.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.HorizontalDivider
import org.fetchbird.android.R
import org.fetchbird.android.ui.navigation.FetchbirdRoutes
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun FetchbirdMainTopBar(
    subtitle: String,
    isOnline: Boolean,
    isDarkTheme: Boolean = true,
    onToggleTheme: () -> Unit = {},
    onOpenBrowser: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenOnboarding: () -> Unit
) {
    Surface(
        color = FetchbirdTokens.Surface,
        tonalElevation = 0.dp
    ) {
        Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(64.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_fetchbird_brand),
                    contentDescription = "Fetchbird Brand Icon",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "FetchBird",
                            style = FetchbirdType.BrandWordmark,
                            color = FetchbirdTokens.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(FetchbirdTokens.SurfaceContainerHigh)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isOnline) FetchbirdTokens.StatusSuccess
                                        else FetchbirdTokens.StatusWarning
                                    )
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isOnline) "ONL" else "OFF",
                                style = FetchbirdType.LabelSm,
                                color = if (isOnline) FetchbirdTokens.Primary else FetchbirdTokens.StatusWarning,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Text(
                        text = subtitle,
                        style = FetchbirdType.LabelSm,
                        color = FetchbirdTokens.OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactIconAction(
                    onClick = onToggleTheme,
                    contentDescription = if (isDarkTheme) "Switch to White Mode" else "Switch to Dark Mode",
                    icon = if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                    tint = if (isDarkTheme) FetchbirdTokens.StatusWarning else FetchbirdTokens.Primary,
                    size = 36.dp,
                    iconSize = 18.dp,
                    containerColor = FetchbirdTokens.SurfaceContainer
                )
                CompactIconAction(
                    onClick = onOpenBrowser,
                    contentDescription = "Browser & Media Sniffer",
                    icon = Icons.Outlined.Language,
                    tint = FetchbirdTokens.Secondary,
                    size = 36.dp,
                    iconSize = 19.dp,
                    containerColor = FetchbirdTokens.SurfaceContainer
                )
                CompactIconAction(
                    onClick = onOpenDiagnostics,
                    contentDescription = "Diagnostic Logs",
                    icon = Icons.Outlined.Terminal,
                    tint = FetchbirdTokens.OnSurfaceVariant,
                    size = 36.dp,
                    iconSize = 18.dp,
                    containerColor = FetchbirdTokens.SurfaceContainer
                )
                CompactIconAction(
                    onClick = onOpenOnboarding,
                    contentDescription = "Permissions & Setup",
                    icon = Icons.Outlined.Person,
                    tint = FetchbirdTokens.OnPrimary,
                    size = 36.dp,
                    iconSize = 18.dp,
                    containerColor = FetchbirdTokens.Primary
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.2f))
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
        color = FetchbirdTokens.Surface
    ) {
        Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(64.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Go back",
                        tint = FetchbirdTokens.OnSurface
                    )
                }
                Image(
                    painter = painterResource(id = R.drawable.ic_fetchbird_brand),
                    contentDescription = "Fetchbird Brand Icon",
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    style = FetchbirdType.HeadlineSm,
                    color = FetchbirdTokens.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (trailing != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    trailing()
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.2f))
        }
    }
}

private data class BottomNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

@Composable
fun FetchbirdBottomNavBar(
    currentRoute: String,
    onNavigate: (String) -> Unit
) {
    val tabs = listOf(
        BottomNavTab(FetchbirdRoutes.DOWNLOADS_HOME, "DOWNLOADS", Icons.Outlined.Download),
        BottomNavTab(FetchbirdRoutes.QUEUE_MANAGEMENT, "QUEUE", Icons.AutoMirrored.Outlined.FormatListBulleted),
        BottomNavTab(FetchbirdRoutes.ACTIVITY_HISTORY, "ACTIVITY", Icons.Outlined.History),
        BottomNavTab(FetchbirdRoutes.SETTINGS, "SETTINGS", Icons.Outlined.Settings)
    )
    Surface(
        color = FetchbirdTokens.Surface
    ) {
        Column {
            HorizontalDivider(thickness = 1.dp, color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.2f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(74.dp)
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val selected = currentRoute == tab.route
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onNavigate(tab.route) }
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(48.dp)
                            .height(28.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) FetchbirdTokens.Primary.copy(alpha = 0.14f)
                                else Color.Transparent
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = if (selected) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        style = FetchbirdType.LabelSm,
                        color = if (selected) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        }
    }
}

@Composable
fun FetchbirdAddFab(onClick: () -> Unit) {
    FloatingActionButton(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        containerColor = FetchbirdTokens.Primary,
        contentColor = FetchbirdTokens.OnPrimary,
        modifier = Modifier.size(56.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = "Add Download",
            modifier = Modifier.size(28.dp)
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
            .size(size)
            .clip(shape)
            .background(containerColor)
            .clickable(role = Role.Button, onClick = onClick),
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

@Composable
fun StatusBadge(
    text: String,
    textColor: Color,
    containerColor: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(containerColor)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = FetchbirdType.LabelSm,
            color = textColor,
            fontWeight = FontWeight.SemiBold,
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
        val pts = if (samples.isEmpty()) listOf(0L, 0L) else if (samples.size == 1) listOf(samples[0], samples[0]) else samples
        val maxVal = (pts.maxOrNull() ?: 1L).coerceAtLeast(1L).toFloat()
        val w = size.width
        val h = size.height
        val stepX = w / (pts.size - 1).coerceAtLeast(1)

        linePath.reset()
        fillPath.reset()
        pts.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = h - ((v.toFloat() / maxVal) * (h * 0.85f)) - (h * 0.05f)
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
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
        val lastY = h - ((pts.last().toFloat() / maxVal) * (h * 0.85f)) - (h * 0.05f)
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
            .clip(RoundedCornerShape(10.dp))
            .background(FetchbirdTokens.SurfaceContainerLow)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(FetchbirdTokens.SurfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = leadingTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
            }
            Column {
                Text(text = title, style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface, fontWeight = FontWeight.Medium)
                Text(text = subtitle, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = FetchbirdTokens.OnPrimary,
                checkedTrackColor = FetchbirdTokens.Primary,
                uncheckedThumbColor = FetchbirdTokens.Outline,
                uncheckedTrackColor = FetchbirdTokens.SurfaceContainerHighest
            )
        )
    }
}
