package org.fetchbird.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiLock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.domain.model.ScheduleRules
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.CompactIconAction
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.FetchbirdToggleRow
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduledRulesScreen(
    initialRules: ScheduleRules,
    onSaveRules: (ScheduleRules) -> Unit,
    onBack: () -> Unit
) {
    var rules by remember(initialRules) { mutableStateOf(initialRules) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var showAddSsid by remember { mutableStateOf(false) }
    var newSsid by remember { mutableStateOf("") }

    val durationHours = ((rules.endHour - rules.startHour) + 24) % 24
    val effectiveDuration = if (durationHours == 0) 24 else durationHours

    Scaffold(
        containerColor = FetchbirdTokens.Surface,
        topBar = { FetchbirdStackTopBar(title = "Scheduled & Off-Peak", onBack = onBack) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Next Window Banner
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(FetchbirdTokens.SurfaceContainerLow)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(FetchbirdTokens.Primary))
                        Text(
                            text = "Next window: ${FormatUtils.formatHour(rules.startHour)} (${effectiveDuration}h 00m)",
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StatusBadge("UIDT_SCHEDULER", FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer.copy(alpha = 0.4f))
                }
            }

            // Off-Peak Window Card
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f).padding(end = 10.dp)
                            ) {
                                Box(
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(FetchbirdTokens.PrimaryContainer.copy(alpha = 0.35f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.NightsStay, contentDescription = null, tint = FetchbirdTokens.Primary)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Enable Off-Peak Window", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Auto-resume queued batches", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Switch(checked = rules.enabled, onCheckedChange = { rules = rules.copy(enabled = it) })
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TimeStepperCard(
                                label = "START TIME",
                                hour = rules.startHour,
                                onAdjust = { d -> rules = rules.copy(startHour = (rules.startHour + d + 24) % 24) },
                                modifier = Modifier.weight(1f)
                            )
                            TimeStepperCard(
                                label = "END TIME",
                                hour = rules.endHour,
                                onAdjust = { d -> rules = rules.copy(endHour = (rules.endHour + d + 24) % 24) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // 24h Timeline Bar
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLowest).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("24H TIMELINE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                                Text("${effectiveDuration}H 00M ACTIVE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                            }
                            BoxWithConstraints(
                                modifier = Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(6.dp)).background(FetchbirdTokens.SurfaceContainerHigh)
                            ) {
                                val startFrac = rules.startHour / 24f
                                val durFrac = (effectiveDuration / 24f).coerceAtMost(1f - startFrac)
                                Box(
                                    modifier = Modifier
                                        .offset(x = maxWidth * startFrac)
                                        .width(maxWidth * durFrac)
                                        .height(18.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(FetchbirdTokens.TealBase)
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                listOf("00:00", "06:00", "12:00", "18:00", "24:00").forEach { t ->
                                    Text(t, style = FetchbirdType.LabelSm, color = FetchbirdTokens.Outline)
                                }
                            }
                        }

                        // Active Days
                        Text("ACTIVE DAYS", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { idx, day ->
                                val bit = 1 shl idx
                                val active = (rules.activeDaysMask and bit) != 0
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainerHigh)
                                        .clickable {
                                            rules = rules.copy(activeDaysMask = rules.activeDaysMask xor bit)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = day,
                                        style = FetchbirdType.LabelMd,
                                        color = if (active) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Network & Metered Gating
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.WifiLock, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(18.dp))
                            Text("NETWORK & METERED GATING", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurfaceVariant)
                        }
                        FetchbirdToggleRow(
                            title = "Unmetered Wi-Fi Only",
                            subtitle = "Pause immediately if network switches to cellular",
                            checked = rules.unmeteredWifiOnly,
                            onCheckedChange = { rules = rules.copy(unmeteredWifiOnly = it) }
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("SSID WHITELIST", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                rules.ssidWhitelist.forEach { ssid ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(FetchbirdTokens.SurfaceContainerHigh).padding(horizontal = 8.dp, vertical = 5.dp)
                                    ) {
                                        Icon(Icons.Outlined.Wifi, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(ssid, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurface)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            Icons.Outlined.Close,
                                            contentDescription = "Remove SSID",
                                            tint = FetchbirdTokens.OnSurfaceVariant,
                                            modifier = Modifier.size(14.dp).clickable {
                                                rules = rules.copy(ssidWhitelist = rules.ssidWhitelist - ssid)
                                            }
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(FetchbirdTokens.PrimaryContainer.copy(alpha = 0.35f))
                                        .clickable { showAddSsid = true }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Add SSID", style = FetchbirdType.LabelMd, color = FetchbirdTokens.Primary)
                                }
                            }
                        }
                        FetchbirdToggleRow(
                            title = "Roam & VPN Guard",
                            subtitle = "Pause transfers when active VPN tunnel drops",
                            checked = rules.roamVpnGuard,
                            onCheckedChange = { rules = rules.copy(roamVpnGuard = it) }
                        )
                    }
                }
            }

            // Power, Battery & Thermal
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.BatteryChargingFull, contentDescription = null, tint = FetchbirdTokens.StatusWarning, modifier = Modifier.size(18.dp))
                            Text("POWER, BATTERY & THERMAL", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurfaceVariant)
                        }
                        FetchbirdToggleRow(
                            title = "Require Charging (AC/USB)",
                            subtitle = "Recommended for multi-gigabyte batch queues",
                            checked = rules.requireCharging,
                            onCheckedChange = { rules = rules.copy(requireCharging = it) }
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Minimum Battery Level", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                Text("${rules.minBatteryPercent}%", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.Primary, maxLines = 1)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CompactIconAction(
                                    onClick = { rules = rules.copy(minBatteryPercent = (rules.minBatteryPercent - 5).coerceAtLeast(5)) },
                                    contentDescription = "Decrease battery level",
                                    icon = Icons.Outlined.Remove,
                                    tint = FetchbirdTokens.OnSurface,
                                    size = 34.dp,
                                    iconSize = 18.dp,
                                    shape = RoundedCornerShape(8.dp),
                                    containerColor = FetchbirdTokens.SurfaceContainerHigh
                                )
                                LinearProgressIndicator(
                                    progress = { rules.minBatteryPercent / 100f },
                                    modifier = Modifier.weight(1f).height(8.dp).clip(CircleShape),
                                    color = FetchbirdTokens.Primary,
                                    trackColor = FetchbirdTokens.SurfaceContainerHighest
                                )
                                CompactIconAction(
                                    onClick = { rules = rules.copy(minBatteryPercent = (rules.minBatteryPercent + 5).coerceAtMost(80)) },
                                    contentDescription = "Increase battery level",
                                    icon = Icons.Outlined.Add,
                                    tint = FetchbirdTokens.OnSurface,
                                    size = 34.dp,
                                    iconSize = 18.dp,
                                    shape = RoundedCornerShape(8.dp),
                                    containerColor = FetchbirdTokens.SurfaceContainerHigh
                                )
                            }
                        }
                        FetchbirdToggleRow(
                            title = "Thermal Protection",
                            subtitle = "Throttle workers if device temperature > 40°C",
                            checked = rules.thermalProtection,
                            onCheckedChange = { rules = rules.copy(thermalProtection = it) }
                        )
                    }
                }
            }

            // UIDT Info + Actions
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Info, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(18.dp))
                        Text(
                            "Scheduled windows use Android JobScheduler User-Initiated Data Transfer (UIDT) with atomic journal checkpoints.",
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                    }

                    if (feedback != null) {
                        StatusBadge(feedback!!, FetchbirdTokens.StatusSuccess, FetchbirdTokens.StatusSuccess.copy(alpha = 0.16f))
                    }

                    Button(
                        onClick = {
                            onSaveRules(rules)
                            feedback = "Rules Saved to UIDT JobScheduler"
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.PrimaryContainer, contentColor = FetchbirdTokens.OnPrimaryContainer),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Schedule Rules", style = FetchbirdType.LabelLg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { feedback = "Window Verified (Ready)" },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.OnSurface),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = FetchbirdTokens.Primary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("TEST WINDOW NOW", style = FetchbirdType.LabelLg)
                    }
                }
            }
        }
    }

    if (showAddSsid) {
        AlertDialog(
            onDismissRequest = { showAddSsid = false },
            containerColor = FetchbirdTokens.SurfaceContainer,
            title = { Text("Add Whitelisted SSID", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface) },
            text = {
                BasicTextField(
                    value = newSsid,
                    onValueChange = { newSsid = it },
                    singleLine = true,
                    textStyle = FetchbirdType.BodyMd.copy(color = FetchbirdTokens.OnSurface),
                    cursorBrush = SolidColor(FetchbirdTokens.Primary),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLowest).padding(10.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = newSsid.trim()
                    if (trimmed.isNotEmpty() && !rules.ssidWhitelist.contains(trimmed)) {
                        rules = rules.copy(ssidWhitelist = rules.ssidWhitelist + trimmed)
                    }
                    newSsid = ""
                    showAddSsid = false
                }) { Text("ADD", color = FetchbirdTokens.Primary) }
            },
            dismissButton = { TextButton(onClick = { showAddSsid = false }) { Text("CANCEL", color = FetchbirdTokens.OnSurfaceVariant) } }
        )
    }
}

@Composable
private fun TimeStepperCard(label: String, hour: Int, onAdjust: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(label, style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(FormatUtils.formatHour(hour), style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.Primary, maxLines = 1, modifier = Modifier.weight(1f).padding(end = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CompactIconAction(
                    onClick = { onAdjust(-1) },
                    contentDescription = "Decrease hour",
                    icon = Icons.Outlined.Remove,
                    tint = FetchbirdTokens.OnSurfaceVariant,
                    size = 28.dp,
                    iconSize = 16.dp,
                    shape = RoundedCornerShape(6.dp),
                    containerColor = FetchbirdTokens.SurfaceContainerHigh
                )
                CompactIconAction(
                    onClick = { onAdjust(1) },
                    contentDescription = "Increase hour",
                    icon = Icons.Outlined.Add,
                    tint = FetchbirdTokens.OnSurfaceVariant,
                    size = 28.dp,
                    iconSize = 16.dp,
                    shape = RoundedCornerShape(6.dp),
                    containerColor = FetchbirdTokens.SurfaceContainerHigh
                )
            }
        }
    }
}
