package org.disasternet.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.disasternet.app.R
import org.disasternet.app.domain.model.DeliveryState
import org.disasternet.app.domain.model.LocationPrecision
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.ResourceCategory
import org.disasternet.app.ui.components.BannerTone
import org.disasternet.app.ui.components.DeliveryStateChip
import org.disasternet.app.ui.components.DisasterNetTopBar
import org.disasternet.app.ui.components.HonestBanner
import org.disasternet.app.ui.components.formatExpiryRemaining
import org.disasternet.app.ui.components.formatRelativeAge
import org.disasternet.app.ui.components.parseResourceBody
import org.disasternet.app.ui.viewmodel.DisasterNetUiState

@Composable
fun ResourceBoardScreen(
    state: DisasterNetUiState,
    onBack: () -> Unit,
    onRequestLocationFix: (LocationPrecision) -> Unit,
    onPostResource: (ResourceCategory, String, String, String, LocationPrecision, String?) -> Unit
) {
    var selectedFilter by remember { mutableStateOf<ResourceCategory?>(null) }
    var showPostDialog by remember { mutableStateOf(false) }
    var updateTargetId by remember { mutableStateOf<String?>(null) }

    val activeResources = remember(state.allMessages, selectedFilter) {
        state.allMessages
            .filter { it.kind == MessageKind.RESOURCE && it.status != DeliveryState.EXPIRED }
            .mapNotNull { msg ->
                val body = parseResourceBody(msg) ?: return@mapNotNull null
                if (selectedFilter != null && body.category != selectedFilter) null else msg to body
            }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        DisasterNetTopBar(title = stringResource(R.string.resources_title), onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                HonestBanner(
                    text = stringResource(R.string.resources_privacy_warning),
                    tone = BannerTone.WARNING
                )
            }

            item {
                Button(
                    onClick = {
                        updateTargetId = null
                        showPostDialog = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.resources_post_new))
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedFilter == null,
                        onClick = { selectedFilter = null },
                        label = { Text(stringResource(R.string.resources_cat_all)) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                    ResourceCategory.entries.forEach { cat ->
                        val label = when (cat) {
                            ResourceCategory.FOOD -> stringResource(R.string.resources_cat_food)
                            ResourceCategory.WATER -> stringResource(R.string.resources_cat_water)
                            ResourceCategory.SHELTER -> stringResource(R.string.resources_cat_shelter)
                            ResourceCategory.MEDICAL_SUPPLIES -> stringResource(R.string.resources_cat_medical)
                            ResourceCategory.POWER -> stringResource(R.string.resources_cat_power)
                            ResourceCategory.OTHER -> stringResource(R.string.resources_cat_other)
                        }
                        FilterChip(
                            selected = selectedFilter == cat,
                            onClick = { selectedFilter = cat },
                            label = { Text(label) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }
            }

            if (activeResources.isEmpty()) {
                item {
                    HonestBanner(text = stringResource(R.string.resources_empty), tone = BannerTone.INFO)
                }
            } else {
                items(activeResources, key = { it.first.id }) { (msg, body) ->
                    val authorAlias = if (msg.isLocal) {
                        state.settings.alias
                    } else {
                        state.allPeers.find { it.peerId == msg.senderId }?.alias ?: msg.senderId.take(8)
                    }
                    OutlinedCard(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${body.category.name}: ${body.title}", style = MaterialTheme.typography.titleMedium)
                                DeliveryStateChip(msg.status, msg.isLocal)
                            }
                            HonestBanner(
                                text = if (body.authorityVerified) {
                                    stringResource(R.string.resources_authority_label)
                                } else {
                                    stringResource(R.string.resources_community_label)
                                },
                                tone = if (body.authorityVerified) BannerTone.SAFE else BannerTone.INFO
                            )
                            if (body.details.isNotBlank()) {
                                Text(body.details, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (body.capacity.isNotBlank()) {
                                Text("Capacity: ${body.capacity}", style = MaterialTheme.typography.bodyMedium)
                            }
                            body.location?.let { loc ->
                                Text(
                                    text = "Approx. location: ${"%.3f".format(loc.lat)}, ${"%.3f".format(loc.lon)} (coarse)",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            Text(
                                text = "By $authorAlias • ${formatRelativeAge(msg.createdAt)} • ${formatExpiryRemaining(msg.expiresAt)}",
                                style = MaterialTheme.typography.labelMedium
                            )
                            OutlinedButton(
                                onClick = {
                                    updateTargetId = msg.id
                                    showPostDialog = true
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Post Update")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPostDialog) {
        var category by remember { mutableStateOf(ResourceCategory.WATER) }
        var title by remember { mutableStateOf("") }
        var details by remember { mutableStateOf("") }
        var capacity by remember { mutableStateOf("") }
        var attachCoarse by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showPostDialog = false },
            title = { Text(stringResource(R.string.resources_post_new)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ResourceCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat.name) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Resource Title (e.g., Drinking Water Point)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = capacity,
                        onValueChange = { capacity = it },
                        label = { Text("Capacity / Quantity (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = details,
                        onValueChange = { details = it },
                        label = { Text("Notes / Hours") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !attachCoarse,
                            onClick = { attachCoarse = false },
                            label = { Text("No Location") }
                        )
                        FilterChip(
                            selected = attachCoarse,
                            onClick = {
                                attachCoarse = true
                                onRequestLocationFix(LocationPrecision.COARSE_1KM)
                            },
                            label = { Text("Attach Coarse (~1 km)") }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        onPostResource(
                            category,
                            title,
                            details,
                            capacity,
                            if (attachCoarse) LocationPrecision.COARSE_1KM else LocationPrecision.OFF,
                            updateTargetId
                        )
                        showPostDialog = false
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showPostDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
