package com.meterpulse.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meterpulse.app.R
import com.meterpulse.app.domain.backup.AutoBackupPolicy
import com.meterpulse.app.domain.backup.AutoBackupStatus
import com.meterpulse.app.domain.backup.BackupHealthAssessment
import com.meterpulse.app.domain.backup.BackupHealthStatus
import com.meterpulse.app.domain.backup.BackupQuickAction
import com.meterpulse.app.domain.usecase.SettingsHubTone
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals

/**
 * Calm Hub navigation row with leading icon tile, title, live 1-line summary (optional semantic
 * status dot for WARNING/ERROR), and trailing chevron (`>= 56.dp` touch height).
 */
@Composable
internal fun SettingsHubRow(
    icon: ImageVector,
    title: String,
    summary: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: SettingsHubTone = SettingsHubTone.NEUTRAL,
    enabled: Boolean = true,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val summaryColor = when (tone) {
        SettingsHubTone.ERROR -> MaterialTheme.colorScheme.error
        SettingsHubTone.WARNING -> semantic.balanceOnTrack
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusDotColor: Color? = when (tone) {
        SettingsHubTone.ERROR -> MaterialTheme.colorScheme.error
        SettingsHubTone.WARNING -> semantic.balanceOnTrack
        else -> null
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(38.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (statusDotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusDotColor),
                    )
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                    color = summaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
internal fun PortabilityActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun BackupHealthBanner(
    assessment: BackupHealthAssessment,
    isBusy: Boolean,
    onRunQuickAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val containerColor = when (assessment.status) {
        BackupHealthStatus.AUTO_BACKUP_ERROR -> MaterialTheme.colorScheme.errorContainer
        BackupHealthStatus.OVERDUE -> semantic.balanceOnTrackContainer
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val iconTint = when (assessment.status) {
        BackupHealthStatus.AUTO_BACKUP_ERROR -> MaterialTheme.colorScheme.onErrorContainer
        BackupHealthStatus.OVERDUE -> semantic.balanceOnTrack
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val titleColor = when (assessment.status) {
        BackupHealthStatus.AUTO_BACKUP_ERROR -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val bodyColor = when (assessment.status) {
        BackupHealthStatus.AUTO_BACKUP_ERROR -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val icon = when (assessment.status) {
        BackupHealthStatus.AUTO_BACKUP_ERROR,
        BackupHealthStatus.OVERDUE,
        -> Icons.Rounded.Warning
        else -> Icons.Rounded.Info
    }

    val titleText = when (assessment.status) {
        BackupHealthStatus.NEVER_BACKED_UP -> stringResource(R.string.backup_banner_never_title)
        BackupHealthStatus.OVERDUE -> stringResource(
            R.string.backup_banner_overdue_title,
            assessment.daysSinceLastBackup ?: AutoBackupPolicy.DEFAULT_REMINDER_MAX_AGE_DAYS,
        )
        BackupHealthStatus.AUTO_BACKUP_ERROR -> stringResource(R.string.backup_banner_error_title)
        else -> ""
    }
    val bodyText = when (assessment.status) {
        BackupHealthStatus.NEVER_BACKED_UP -> stringResource(R.string.backup_banner_never_body)
        BackupHealthStatus.OVERDUE -> stringResource(R.string.backup_banner_overdue_body)
        BackupHealthStatus.AUTO_BACKUP_ERROR -> if (assessment.autoBackupErrorStatus == AutoBackupStatus.PERMISSION_REVOKED) {
            stringResource(R.string.autobackup_status_permission_revoked)
        } else {
            stringResource(
                R.string.autobackup_status_write_error,
                assessment.errorDetail ?: "I/O",
            )
        }
        else -> ""
    }
    val actionLabel = when (assessment.recommendedAction) {
        BackupQuickAction.RECONNECT_AUTO_BACKUP_FOLDER -> stringResource(R.string.backup_banner_action_check_folder)
        else -> stringResource(R.string.backup_banner_action_backup_now)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = if (assessment.status == BackupHealthStatus.NEVER_BACKED_UP) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = titleText,
                    tint = iconTint,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(18.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                        color = titleColor,
                    )
                    Text(
                        text = bodyText,
                        style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                        color = bodyColor,
                    )
                }
            }

            if (assessment.recommendedAction != BackupQuickAction.NONE) {
                FilledTonalButton(
                    onClick = onRunQuickAction,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = if (assessment.recommendedAction == BackupQuickAction.RECONNECT_AUTO_BACKUP_FOLDER) {
                            Icons.Rounded.FolderOpen
                        } else {
                            Icons.Rounded.Backup
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = actionLabel,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}
