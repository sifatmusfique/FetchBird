package org.fetchbird.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FetchBirdCard(
    modifier: Modifier = Modifier,
    containerColor: Color = FetchbirdTokens.Surface,
    borderColor: Color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.8f),
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(FetchBirdSpacing.Lg),
    content: @Composable ColumnScope.() -> Unit
) {
    val baseMod = modifier.fillMaxWidth()
    val clickMod = when {
        onLongClick != null -> {
            baseMod
                .clip(FetchBirdShapes.Card)
                .combinedClickable(
                    role = Role.Button,
                    onClick = { onClick?.invoke() },
                    onLongClick = onLongClick
                )
        }
        onClick != null -> {
            baseMod
                .clip(FetchBirdShapes.Card)
                .clickable(role = Role.Button, onClick = onClick)
        }
        else -> baseMod
    }
    Surface(
        modifier = clickMod,
        color = containerColor,
        shape = FetchBirdShapes.Card,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics { heading() },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)) {
            Text(
                text = title,
                style = FetchbirdType.SectionHeading,
                color = FetchbirdTokens.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!supportingText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = supportingText,
                    style = FetchbirdType.Supporting,
                    color = FetchbirdTokens.OnSurfaceVariant
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
fun SettingsGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
    ) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = FetchbirdType.SectionHeading,
                color = FetchbirdTokens.OnSurface,
                modifier = Modifier
                    .padding(horizontal = FetchBirdSpacing.Xs)
                    .semantics { heading() }
            )
        }
        Surface(
            color = FetchbirdTokens.Surface,
            shape = FetchBirdShapes.Card,
            border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.8f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
fun SettingsDivider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.6f),
        modifier = Modifier.padding(horizontal = FetchBirdSpacing.Lg)
    )
}

@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = FetchbirdTokens.Primary,
    subtitle: String? = null,
    valueText: String? = null,
    showChevron: Boolean = true,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val rowMod = modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .let { m ->
            if (onClick != null && enabled) {
                m.clickable(role = Role.Button, onClick = onClick)
            } else {
                m
            }
        }
        .padding(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md)

    Row(
        modifier = rowMod,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = FetchBirdSpacing.Md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) iconTint else FetchbirdTokens.Outline,
                    modifier = Modifier.size(FetchBirdIconSizes.Md)
                )
                Spacer(modifier = Modifier.width(FetchBirdSpacing.Md))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = FetchbirdType.ItemTitle,
                    color = if (enabled) FetchbirdTokens.OnSurface else FetchbirdTokens.Outline
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = FetchbirdType.Supporting,
                        color = FetchbirdTokens.OnSurfaceVariant
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
        ) {
            if (!valueText.isNullOrBlank()) {
                Text(
                    text = valueText,
                    style = FetchbirdType.BodySm,
                    color = FetchbirdTokens.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showChevron && onClick != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    tint = FetchbirdTokens.OnSurfaceVariant,
                    modifier = Modifier.size(FetchBirdIconSizes.Md)
                )
            }
        }
    }
}

@Composable
fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = FetchbirdTokens.Primary,
    subtitle: String? = null,
    enabled: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = FetchBirdSpacing.Md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) iconTint else FetchbirdTokens.Outline,
                    modifier = Modifier.size(FetchBirdIconSizes.Md)
                )
                Spacer(modifier = Modifier.width(FetchBirdSpacing.Md))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = FetchbirdType.ItemTitle,
                    color = if (enabled) FetchbirdTokens.OnSurface else FetchbirdTokens.Outline
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = FetchbirdType.Supporting,
                        color = FetchbirdTokens.OnSurfaceVariant
                    )
                }
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = FetchbirdTokens.OnPrimary,
                checkedTrackColor = FetchbirdTokens.Primary,
                uncheckedThumbColor = FetchbirdTokens.OnSurfaceVariant,
                uncheckedTrackColor = FetchbirdTokens.SurfaceContainerHigh
            )
        )
    }
}

@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    trailingAction: @Composable (() -> Unit)? = null
) {
    Surface(
        color = FetchbirdTokens.SurfaceContainer,
        shape = FetchBirdShapes.Input,
        border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = FetchBirdDimensions.MinTouchTarget)
                .padding(start = FetchBirdSpacing.Md, end = FetchBirdSpacing.Xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = FetchbirdTokens.OnSurfaceVariant,
                modifier = Modifier.size(FetchBirdIconSizes.Md)
            )
            Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = FetchBirdSpacing.Md)
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = FetchbirdType.Body,
                        color = FetchbirdTokens.OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = FetchbirdType.Body.copy(color = FetchbirdTokens.OnSurface),
                    cursorBrush = SolidColor(FetchbirdTokens.Primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Clear search",
                        tint = FetchbirdTokens.OnSurfaceVariant,
                        modifier = Modifier.size(FetchBirdIconSizes.Sm)
                    )
                }
            }
            if (trailingAction != null) {
                trailingAction()
            }
        }
    }
}

@Immutable
data class FilterChipItem<T>(
    val value: T,
    val label: String,
    val count: Int? = null,
    val isAlert: Boolean = false
)

@Composable
fun <T> FilterChipGroup(
    items: List<FilterChipItem<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { chip ->
            val isSelected = chip.value == selected
            val containerColor = if (isSelected) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.Surface
            val labelColor = if (isSelected) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurfaceVariant
            val borderColor = if (isSelected) FetchbirdTokens.Primary.copy(alpha = 0.45f) else FetchbirdTokens.OutlineVariant
            val countContainer = when {
                isSelected -> FetchbirdTokens.Surface.copy(alpha = 0.72f)
                chip.isAlert && (chip.count ?: 0) > 0 -> FetchbirdTokens.ErrorContainer
                else -> FetchbirdTokens.SurfaceContainer
            }
            val countColor = when {
                isSelected -> FetchbirdTokens.OnPrimaryContainer
                chip.isAlert && (chip.count ?: 0) > 0 -> FetchbirdTokens.OnErrorContainer
                else -> FetchbirdTokens.OnSurfaceVariant
            }
            Surface(
                color = containerColor,
                shape = FetchBirdShapes.Chip,
                border = BorderStroke(1.dp, borderColor),
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .clip(FetchBirdShapes.Chip)
                    .clickable(role = Role.Tab) { onSelect(chip.value) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = FetchBirdSpacing.Md, vertical = FetchBirdSpacing.Sm)
                ) {
                    Text(
                        text = chip.label,
                        style = FetchbirdType.NavLabel,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = labelColor,
                        maxLines = 1
                    )
                    if (chip.count != null) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(FetchBirdShapes.Badge)
                                .background(countContainer)
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "${chip.count}",
                                style = FetchbirdType.Supporting,
                                fontWeight = FontWeight.SemiBold,
                                color = countColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StatusIndicator(
    text: String,
    textColor: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    Row(
        modifier = modifier
            .clip(FetchBirdShapes.Badge)
            .background(containerColor)
            .padding(horizontal = FetchBirdSpacing.Sm, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = text,
            style = FetchbirdType.Supporting,
            fontWeight = FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun EmptyState(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.FolderOpen,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    FetchBirdCard(
        modifier = modifier,
        contentPadding = PaddingValues(FetchBirdSpacing.Xl)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(FetchBirdShapes.Button)
                    .background(FetchbirdTokens.PrimaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = FetchbirdTokens.Primary,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(FetchBirdSpacing.Xs))
            Text(
                text = title,
                style = FetchbirdType.SectionHeading,
                color = FetchbirdTokens.OnSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = description,
                style = FetchbirdType.Body,
                color = FetchbirdTokens.OnSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (primaryActionLabel != null && onPrimaryAction != null) {
                Spacer(modifier = Modifier.height(FetchBirdSpacing.Sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm, Alignment.CenterHorizontally)
                ) {
                    PrimaryButton(
                        text = primaryActionLabel,
                        onClick = onPrimaryAction
                    )
                    if (secondaryActionLabel != null && onSecondaryAction != null) {
                        SecondaryButton(
                            text = secondaryActionLabel,
                            onClick = onSecondaryAction
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ErrorState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    retryLabel: String = "Retry",
    onRetry: (() -> Unit)? = null
) {
    FetchBirdCard(
        modifier = modifier,
        borderColor = FetchbirdTokens.Error.copy(alpha = 0.4f)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = FetchbirdTokens.Error,
                    modifier = Modifier.size(FetchBirdIconSizes.Md)
                )
                Text(
                    text = title,
                    style = FetchbirdType.SectionHeading,
                    color = FetchbirdTokens.Error
                )
            }
            Text(
                text = message,
                style = FetchbirdType.Body,
                color = FetchbirdTokens.OnSurfaceVariant
            )
            if (onRetry != null) {
                SecondaryButton(
                    text = retryLabel,
                    onClick = onRetry
                )
            }
        }
    }
}

@Composable
fun LoadingState(
    message: String,
    modifier: Modifier = Modifier
) {
    FetchBirdCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = FetchbirdTokens.Primary
            )
            Text(
                text = message,
                style = FetchbirdType.Body,
                color = FetchbirdTokens.OnSurfaceVariant
            )
        }
    }
}

@Composable
fun MetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    valueColor: Color = FetchbirdTokens.OnSurface
) {
    Surface(
        color = FetchbirdTokens.SurfaceContainer,
        shape = FetchBirdShapes.Button,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(FetchBirdSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
        ) {
            Text(
                text = label,
                style = FetchbirdType.Supporting,
                color = FetchbirdTokens.OnSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = FetchbirdType.MonoMetricMd,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!caption.isNullOrBlank()) {
                Text(
                    text = caption,
                    style = FetchbirdType.Supporting,
                    color = FetchbirdTokens.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun ConfirmationDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = "Cancel",
    isDestructive: Boolean = false
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FetchbirdTokens.Surface,
        title = {
            Text(
                text = title,
                style = FetchbirdType.SectionHeading,
                color = FetchbirdTokens.OnSurface
            )
        },
        text = {
            Text(
                text = message,
                style = FetchbirdType.Body,
                color = FetchbirdTokens.OnSurfaceVariant
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.defaultMinSize(minHeight = FetchBirdDimensions.MinTouchTarget)
            ) {
                Text(
                    text = confirmLabel,
                    style = FetchbirdType.ButtonLabel,
                    color = if (isDestructive) FetchbirdTokens.Error else FetchbirdTokens.Primary
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = FetchBirdDimensions.MinTouchTarget)
            ) {
                Text(
                    text = dismissLabel,
                    style = FetchbirdType.ButtonLabel,
                    color = FetchbirdTokens.OnSurfaceVariant
                )
            }
        }
    )
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = FetchBirdShapes.Button,
        colors = ButtonDefaults.buttonColors(
            containerColor = FetchbirdTokens.Primary,
            contentColor = FetchbirdTokens.OnPrimary,
            disabledContainerColor = FetchbirdTokens.SurfaceContainerHigh,
            disabledContentColor = FetchbirdTokens.Outline
        ),
        contentPadding = PaddingValues(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md),
        modifier = modifier.heightIn(min = FetchBirdDimensions.ButtonHeight)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(FetchBirdIconSizes.Sm)
            )
            Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
        }
        Text(
            text = text,
            style = FetchbirdType.ButtonLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = FetchBirdShapes.Button,
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) FetchbirdTokens.OutlineVariant else FetchbirdTokens.OutlineVariant.copy(alpha = 0.4f)
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = FetchbirdTokens.OnSurface,
            disabledContentColor = FetchbirdTokens.Outline
        ),
        contentPadding = PaddingValues(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md),
        modifier = modifier.heightIn(min = FetchBirdDimensions.ButtonHeight)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(FetchBirdIconSizes.Sm)
            )
            Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
        }
        Text(
            text = text,
            style = FetchbirdType.ButtonLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Contextual action bar shown during long-press multi-selection for batch delete and Select All. */
@Composable
fun SelectionActionBar(
    visible: Boolean,
    selectedCount: Int,
    allSelected: Boolean,
    onClearSelection: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(visible = visible, modifier = modifier) {
        Surface(
            color = FetchbirdTokens.Surface,
            border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FetchBirdSpacing.ScreenHorizontal, vertical = FetchBirdSpacing.Xs),
            shape = FetchBirdShapes.Card
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = FetchBirdSpacing.Sm, vertical = FetchBirdSpacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onClearSelection,
                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Cancel selection",
                            tint = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                    Text(
                        text = "$selectedCount selected",
                        style = FetchbirdType.ItemTitle,
                        color = FetchbirdTokens.OnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onToggleSelectAll,
                        modifier = Modifier.defaultMinSize(minHeight = FetchBirdDimensions.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DoneAll,
                            contentDescription = null,
                            tint = FetchbirdTokens.Primary,
                            modifier = Modifier.size(FetchBirdIconSizes.Sm)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (allSelected) "Deselect all" else "Select all",
                            style = FetchbirdType.ButtonLabel,
                            color = FetchbirdTokens.Primary,
                            maxLines = 1
                        )
                    }
                    IconButton(
                        onClick = onDeleteSelected,
                        enabled = selectedCount > 0,
                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete selected",
                            tint = if (selectedCount > 0) FetchbirdTokens.Error else FetchbirdTokens.Outline
                        )
                    }
                }
            }
        }
    }
}

/** Fixed-size circular check badge shown on selectable cards without shifting layout bounds. */
@Composable
fun SelectionCheckBadge(
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(if (selected) FetchbirdTokens.Primary else Color.Transparent)
            .border(
                width = 1.5.dp,
                color = if (selected) FetchbirdTokens.Primary else FetchbirdTokens.Outline,
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "Selected",
                tint = FetchbirdTokens.OnPrimary,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}
