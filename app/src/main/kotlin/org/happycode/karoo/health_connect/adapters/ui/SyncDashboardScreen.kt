package org.happycode.karoo.health_connect.adapters.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.happycode.karoo.health_connect.R
import org.happycode.karoo.health_connect.domain.model.SyncPreferences

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncDashboardScreen(
    uiState: SyncDashboardUiState,
    onConnectSram: () -> Unit,
    onDisconnect: () -> Unit,
    onUpdatePreferences: (SyncPreferences) -> Unit,
    onRequestHealthPermissions: () -> Unit,
    onOpenHealthConnectDataSettings: () -> Unit,
    onSyncNow: () -> Unit,
    onResetSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        },
        modifier = modifier,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SramConnectionCard(
                isAuthenticated = uiState.isAuthenticated,
                isSyncing = uiState.isSyncing,
                onConnectSram = onConnectSram,
                onDisconnect = onDisconnect,
            )

            HealthConnectStatusCard(
                isAvailable = uiState.isHealthConnectAvailable,
                onRequestPermissions = onRequestHealthPermissions,
                onOpenDataSettings = onOpenHealthConnectDataSettings,
            )

            SyncMetricsCard(
                preferences = uiState.preferences,
                onUpdatePreferences = onUpdatePreferences,
            )

            SyncActionCard(
                isSyncing = uiState.isSyncing,
                lastSyncTimestamp = uiState.lastSyncTimestamp?.let {
                    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
                        .withZone(ZoneId.systemDefault())
                        .format(it)
                },
                statusMessage = uiState.statusMessage,
                errorMessage = uiState.errorMessage,
                onSyncNow = onSyncNow,
                onResetSync = onResetSync,
            )
        }
    }
}

@Composable
private fun SramConnectionCard(
    isAuthenticated: Boolean,
    isSyncing: Boolean,
    onConnectSram: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.sram_account_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (isAuthenticated) {
                Text(stringResource(R.string.sram_connected), color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(onClick = onDisconnect) {
                    Text(stringResource(R.string.disconnect))
                }
            } else {
                Text(
                    text = stringResource(R.string.sram_sign_in_description),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onConnectSram,
                    enabled = !isSyncing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.connect_sram_account))
                }
            }
        }
    }
}

@Composable
private fun HealthConnectStatusCard(
    isAvailable: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenDataSettings: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.health_connect_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))

            val statusText = when {
                isAvailable -> stringResource(R.string.health_connect_available)
                else -> stringResource(R.string.health_connect_not_available)
            }
            Text(statusText, style = MaterialTheme.typography.bodyMedium)

            if (isAvailable) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(onClick = onRequestPermissions) {
                    Text(stringResource(R.string.check_grant_permissions))
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.health_connect_priority_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(onClick = onOpenDataSettings) {
                    Text(stringResource(R.string.manage_data_priority))
                }
            }
        }
    }
}

@Composable
private fun SyncMetricsCard(
    preferences: SyncPreferences,
    onUpdatePreferences: (SyncPreferences) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.metrics_to_sync_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))

            PreferenceToggle(stringResource(R.string.metric_heart_rate), preferences.syncHeartRate) {
                onUpdatePreferences(preferences.copy(syncHeartRate = it))
            }
            PreferenceToggle(stringResource(R.string.metric_power), preferences.syncPower) {
                onUpdatePreferences(preferences.copy(syncPower = it))
            }
            PreferenceToggle(stringResource(R.string.metric_cadence), preferences.syncCadence) {
                onUpdatePreferences(preferences.copy(syncCadence = it))
            }
            PreferenceToggle(stringResource(R.string.metric_speed), preferences.syncSpeed) {
                onUpdatePreferences(preferences.copy(syncSpeed = it))
            }
            PreferenceToggle(stringResource(R.string.metric_calories), preferences.syncCalories) {
                onUpdatePreferences(preferences.copy(syncCalories = it))
            }
            PreferenceToggle(stringResource(R.string.metric_elevation_gain), preferences.syncElevation) {
                onUpdatePreferences(preferences.copy(syncElevation = it))
            }
            PreferenceToggle(stringResource(R.string.metric_gps_route), preferences.syncRoute) {
                onUpdatePreferences(preferences.copy(syncRoute = it))
            }
        }
    }
}

@Composable
private fun PreferenceToggle(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SyncActionCard(
    isSyncing: Boolean,
    lastSyncTimestamp: String?,
    statusMessage: UiText?,
    errorMessage: UiText?,
    onSyncNow: () -> Unit,
    onResetSync: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.sync_activities_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))

            val lastSyncedText = lastSyncTimestamp ?: stringResource(R.string.never)
            Text(stringResource(R.string.last_synced, lastSyncedText), style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onSyncNow,
                enabled = !isSyncing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(stringResource(R.string.sync_now))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedButton(
                onClick = onResetSync,
                enabled = !isSyncing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.reset_sync_history))
            }

            statusMessage?.let {
                Spacer(modifier = Modifier.height(8.dp))
                Text(it.asString(), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
            }

            errorMessage?.let {
                Spacer(modifier = Modifier.height(8.dp))
                Text(it.asString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
