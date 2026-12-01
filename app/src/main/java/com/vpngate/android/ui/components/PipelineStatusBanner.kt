package com.vpngate.android.ui.components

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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vpngate.android.ui.PipelineStage

@Composable
fun PipelineStatusBanner(
    stage: PipelineStage,
    stageMessage: String,
    sourceUrl: String?,
    completedCount: Int,
    targetCount: Int,
    errorBanner: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isBusy = stage == PipelineStage.FETCHING_SERVERS ||
        stage == PipelineStage.MEASURING_BASELINE ||
        stage == PipelineStage.BENCHMARKING_SERVERS

    val icon = when (stage) {
        PipelineStage.READY -> Icons.Rounded.CheckCircle
        PipelineStage.ERROR -> Icons.Rounded.ErrorOutline
        PipelineStage.BENCHMARKING_SERVERS,
        PipelineStage.MEASURING_BASELINE -> Icons.Rounded.Speed
        else -> Icons.Rounded.CloudDownload
    }

    val tint = when (stage) {
        PipelineStage.READY -> MaterialTheme.colorScheme.secondary
        PipelineStage.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stageMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    if (!sourceUrl.isNullOrBlank()) {
                        Text(
                            text = "Source: $sourceUrl",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (stage == PipelineStage.ERROR || !errorBanner.isNullOrBlank()) {
                    TextButton(onClick = onRetry) {
                        Text("Retry")
                    }
                }
            }

            if (!errorBanner.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = errorBanner,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (isBusy) {
                Spacer(modifier = Modifier.height(10.dp))
                if (stage == PipelineStage.BENCHMARKING_SERVERS && targetCount > 0) {
                    val progress = (completedCount.toFloat() / targetCount.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
