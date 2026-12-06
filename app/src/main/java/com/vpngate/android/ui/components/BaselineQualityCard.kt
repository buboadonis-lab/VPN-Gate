package com.vpngate.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vpngate.android.model.BaselineConnectionMetrics
import com.vpngate.android.model.ConnectionQualityGrade
import com.vpngate.android.ui.theme.SemanticColors

@Composable
fun BaselineQualityCard(
    baseline: BaselineConnectionMetrics?,
    isBusy: Boolean,
    onRerunBenchmark: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NetworkCheck,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Your Current Internet Baseline",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = baseline?.let { "${it.networkType} · Probe ${it.probeTarget}" }
                                ?: "Waiting for baseline measurement...",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (baseline != null) {
                        val badgeColor = when (baseline.qualityGrade) {
                            ConnectionQualityGrade.EXCELLENT,
                            ConnectionQualityGrade.GOOD -> SemanticColors.success
                            ConnectionQualityGrade.FAIR -> SemanticColors.warning
                            ConnectionQualityGrade.POOR,
                            ConnectionQualityGrade.OFFLINE -> SemanticColors.danger
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = badgeColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = baseline.qualityGrade.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = badgeColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onRerunBenchmark,
                        enabled = !isBusy
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Re-run benchmark"
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                BaselineMetricItem(
                    label = "Ping",
                    value = baseline?.let { if (it.latencyMs > 0) "${it.latencyMs} ms" else "--" } ?: "..."
                )
                BaselineMetricItem(
                    label = "Jitter",
                    value = baseline?.let { if (it.isUsable) "${it.jitterMs} ms" else "--" } ?: "..."
                )
                BaselineMetricItem(
                    label = "Download",
                    value = baseline?.let { FormatUtils.formatMbps(it.downloadMbps) } ?: "..."
                )
                BaselineMetricItem(
                    label = "Success",
                    value = baseline?.let { "${(it.packetSuccessRate * 100).toInt()}%" } ?: "..."
                )
            }
        }
    }
}

@Composable
private fun BaselineMetricItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
    }
}
