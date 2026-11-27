package org.disasternet.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import org.disasternet.app.R
import org.disasternet.app.ui.components.BannerTone
import org.disasternet.app.ui.components.DisasterNetTopBar
import org.disasternet.app.ui.components.HonestBanner
import org.disasternet.app.ui.components.TrustBadge
import org.disasternet.app.ui.components.formatRelativeAge
import org.disasternet.app.ui.viewmodel.DisasterNetUiState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun MeshNetworkScreen(
    state: DisasterNetUiState,
    onBack: () -> Unit
) {
    val textMeasurer = rememberTextMeasurer()
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val textColor = MaterialTheme.colorScheme.onSurface

    val multiHopOrigins = remember(state.allMessages, state.allPeers, state.myPeerId) {
        val directIds = state.liveConnections.values.mapNotNull { it.peerId }.toSet()
        state.allMessages
            .filter { !it.isLocal && it.senderId != state.myPeerId && it.senderId !in directIds }
            .distinctBy { it.senderId }
            .take(8)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        DisasterNetTopBar(title = stringResource(R.string.mesh_title), onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                HonestBanner(
                    text = stringResource(R.string.mesh_incomplete_warning),
                    tone = BannerTone.WARNING
                )
            }

            // Local Observed Link & Multi-hop Graph Canvas
            item {
                OutlinedCard(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Local Observed Graph", style = MaterialTheme.typography.titleMedium)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                        ) {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val directPeers = state.liveConnections.values.toList()
                            val innerRadius = size.minDimension * 0.27f
                            val outerRadius = size.minDimension * 0.43f

                            directPeers.forEachIndexed { idx, conn ->
                                val angle = (2.0 * PI * idx) / directPeers.size.coerceAtLeast(1)
                                val pt = Offset(
                                    x = center.x + (innerRadius * cos(angle)).toFloat(),
                                    y = center.y + (innerRadius * sin(angle)).toFloat()
                                )
                                drawLine(
                                    color = primaryColor,
                                    start = center,
                                    end = pt,
                                    strokeWidth = 5f
                                )
                                drawCircle(color = primaryColor, radius = 18f, center = pt)
                                drawNodeLabel(textMeasurer, conn.alias.take(10), pt, textColor)
                            }

                            multiHopOrigins.forEachIndexed { idx, msg ->
                                val angle = (2.0 * PI * idx) / multiHopOrigins.size.coerceAtLeast(1) + 0.4
                                val pt = Offset(
                                    x = center.x + (outerRadius * cos(angle)).toFloat(),
                                    y = center.y + (outerRadius * sin(angle)).toFloat()
                                )
                                val relayAnchor = if (directPeers.isNotEmpty()) {
                                    val rAngle = (2.0 * PI * (idx % directPeers.size)) / directPeers.size
                                    Offset(
                                        x = center.x + (innerRadius * cos(rAngle)).toFloat(),
                                        y = center.y + (innerRadius * sin(rAngle)).toFloat()
                                    )
                                } else {
                                    center
                                }
                                drawLine(
                                    color = tertiaryColor,
                                    start = relayAnchor,
                                    end = pt,
                                    strokeWidth = 3f,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
                                )
                                drawCircle(color = tertiaryColor, radius = 13f, center = pt)
                                drawNodeLabel(textMeasurer, "${msg.senderId.take(6)} (${msg.observedHops}h)", pt, textColor)
                            }

                            drawCircle(color = secondaryColor, radius = 24f, center = center)
                            drawNodeLabel(textMeasurer, "ME", center, textColor)
                        }
                        Text(
                            text = "Solid: direct link • Dashed: observed indirect relay origin",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            // Measurement Plan Metrics Card (Page 15)
            item {
                val m = state.metrics
                val ratioText = "${"%.0f".format(m.deliveryRatio * 100)}%"
                val medianText = m.medianLatencyMs?.let { "${it}ms" } ?: "—"
                val p95Text = m.p95LatencyMs?.let { "${it}ms" } ?: "—"
                Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(stringResource(R.string.mesh_metrics_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.mesh_sent_delivered, m.sentCount, m.deliveredCount, m.relayedCount),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            stringResource(R.string.mesh_ratio_latency, ratioText, medianText, p95Text),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            stringResource(
                                R.string.mesh_dedup_dropped,
                                m.duplicateSuppressedCount,
                                m.droppedInvalidCount,
                                m.rateLimitedCount
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            item {
                Text(stringResource(R.string.mesh_peers_title), style = MaterialTheme.typography.titleMedium)
            }

            items(state.allPeers, key = { it.peerId }) { peer ->
                OutlinedCard(shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .padding(12.dp)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(peer.alias, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Hops: ${peer.observedHops} • Relays: ${peer.relayCount} • ${formatRelativeAge(peer.lastSeenAt)}",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        TrustBadge(peer.trustState)
                    }
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNodeLabel(
    measurer: TextMeasurer,
    text: String,
    center: Offset,
    color: androidx.compose.ui.graphics.Color
) {
    val result = measurer.measure(text)
    drawText(
        textLayoutResult = result,
        color = color,
        topLeft = Offset(
            x = (center.x - result.size.width / 2f).coerceIn(0f, size.width - result.size.width),
            y = (center.y + 22f).coerceIn(0f, size.height - result.size.height)
        )
    )
}
