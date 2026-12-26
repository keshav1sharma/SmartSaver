package com.smartsaver.android.features.address

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.ui.components.EtaPill
import com.smartsaver.android.ui.components.StoreChip
import com.smartsaver.android.ui.theme.SmartSaverColors
import com.smartsaver.core.connectors.DeliveryPin
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PinPickerScreen(
    viewModel: PinPickerViewModel,
    onPinConfirmed: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SmartSaverColors.CanvasWarm),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Delivery Pin", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Choose your area to check dark-store prices and live ETAs.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        item {
            SelectedPinBanner(pin = state.selectedPin)
        }

        item {
            OpenFreeMapPreviewCard(
                pin = state.selectedPin,
                storeContexts = state.storeContexts,
            )
        }

        item {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::onQueryChanged,
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = "Search area or pincode",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    when {
                        state.isSearching -> CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        state.query.isNotEmpty() -> IconButton(onClick = { viewModel.onQueryChanged("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = SmartSaverColors.SurfaceWhite,
                    unfocusedContainerColor = SmartSaverColors.SurfaceWhite,
                    focusedBorderColor = SmartSaverColors.EmeraldPrimary,
                    unfocusedBorderColor = SmartSaverColors.BorderLight,
                ),
            )
        }

        if (state.suggestions.isNotEmpty()) {
            item {
                Text(
                    "Matching localities",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(state.suggestions, key = { it.placeId }) { suggestion ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.selectSuggestion(suggestion)
                            onPinConfirmed()
                        },
                    color = SmartSaverColors.SurfaceWhite,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SmartSaverColors.BorderLight),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = SmartSaverColors.EmeraldPrimary,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(suggestion.primaryText, style = MaterialTheme.typography.titleMedium)
                            Text(suggestion.secondaryText, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Quick-select Indian localities",
                style = MaterialTheme.typography.titleMedium,
            )
        }

        items(state.presets, key = { it.addressId }) { preset ->
            val isSelected = preset.addressId == state.selectedPin.addressId
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        viewModel.selectPin(preset)
                        onPinConfirmed()
                    },
                color = if (isSelected) SmartSaverColors.SavingsBg else SmartSaverColors.SurfaceWhite,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) SmartSaverColors.EmeraldPrimary else SmartSaverColors.BorderLight,
                ),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(
                                if (isSelected) SmartSaverColors.EmeraldPrimary else Color(0xFFF1F5F9),
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = if (isSelected) Color.White else SmartSaverColors.SlateMuted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(preset.label, style = MaterialTheme.typography.titleMedium)
                            Surface(
                                color = Color(0xFFE2E8F0),
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    preset.pincode,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SmartSaverColors.SlateInk,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(preset.formattedAddress, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StoreCatalog.activeM1Platforms.forEach { platformId ->
                    val eta = state.storeContexts[platformId]?.etaMinutes
                        ?: StoreCatalog.metadata(platformId).defaultEtaMinutes
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        StoreChip(platformId = platformId, compact = true)
                        EtaPill(etaMinutes = eta)
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedPinBanner(pin: DeliveryPin) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SmartSaverColors.EmeraldPrimary,
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.MyLocation,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Delivering to ${pin.label} (${pin.pincode})",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                Text(
                    text = pin.formattedAddress,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.88f),
                )
            }
        }
    }
}

@Composable
private fun OpenFreeMapPreviewCard(
    pin: DeliveryPin,
    storeContexts: Map<com.smartsaver.core.model.PlatformId, com.smartsaver.core.connectors.StoreContext>,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SmartSaverColors.SurfaceWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, SmartSaverColors.BorderLight),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .background(Color(0xFFE6F4EA)),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val gridColor = Color(0xFFCDE7D5)
                    val roadColor = Color.White
                    for (i in 1..5) {
                        val y = size.height * i / 6f
                        drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 2f)
                    }
                    for (i in 1..7) {
                        val x = size.width * i / 8f
                        drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2f)
                    }
                    drawLine(
                        color = roadColor,
                        start = Offset(0f, size.height * 0.72f),
                        end = Offset(size.width, size.height * 0.25f),
                        strokeWidth = 14f,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = roadColor,
                        start = Offset(size.width * 0.22f, 0f),
                        end = Offset(size.width * 0.65f, size.height),
                        strokeWidth = 10f,
                        cap = StrokeCap.Round,
                    )
                    drawCircle(
                        color = Color(0xFF0B875B).copy(alpha = 0.16f),
                        radius = 48f,
                        center = center,
                    )
                    drawCircle(
                        color = Color(0xFF0B875B),
                        radius = 16f,
                        center = center,
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 6f,
                        center = center,
                    )
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    color = SmartSaverColors.SurfaceWhite.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = "OpenFreeMap preview",
                        style = MaterialTheme.typography.labelSmall,
                        color = SmartSaverColors.SlateInk,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                    color = SmartSaverColors.SlateInk.copy(alpha = 0.82f),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    val coords = String.format(Locale.US, "%.4f, %.4f", pin.lat, pin.lng)
                    Text(
                        text = coords,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${storeContexts.size.coerceAtLeast(4)} dark stores active nearby",
                    style = MaterialTheme.typography.bodySmall,
                    color = SmartSaverColors.SlateMuted,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = pin.city,
                    style = MaterialTheme.typography.labelMedium,
                    color = SmartSaverColors.EmeraldPrimary,
                )
            }
        }
    }
}
