package com.smartsaver.android.features.address

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.ui.components.EtaPill
import com.smartsaver.android.ui.components.StoreChip
import com.smartsaver.android.ui.theme.BotanicalMonoStyle
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.android.ui.theme.tabularNums
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PinPickerScreen(
    viewModel: PinPickerViewModel,
    onPinConfirmed: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    fun runGpsDetection() {
        scope.launch {
            viewModel.setLocating(true)
            val location = fetchCurrentDeviceLocation(context)
            if (location == null) {
                viewModel.setLocationError("Could not detect GPS location. Ensure Location is turned on and try again.")
                return@launch
            }
            val geocoderPin = reverseGeocodeWithAndroidGeocoder(context, location.latitude, location.longitude)
            viewModel.resolveAndSelectGpsLocation(location.latitude, location.longitude, geocoderPin)
            focusManager.clearFocus()
            keyboardController?.hide()
            onPinConfirmed()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            runGpsDetection()
        } else {
            viewModel.setLocationError("Location permission denied. Search your area or pincode below instead.")
        }
    }

    fun triggerGpsClick() {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            runGpsDetection()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
    ) {
        // Header
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = scheme.surface,
        ) {
            Column {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Delivery Pin",
                        style = MaterialTheme.typography.headlineLarge,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = "Choose your area to check dark-store prices and live ETAs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(color = scheme.outlineVariant)
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(scheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Active Pin Hero Card
            item {
                SelectedPinBanner(pin = state.selectedPin)
            }

            // GPS Detection Button
            item {
                OutlinedButton(
                    onClick = ::triggerGpsClick,
                    enabled = !state.isLocating,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, scheme.primary),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.chipSurface,
                        contentColor = scheme.primary,
                    ),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    if (state.isLocating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = scheme.primary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Detecting GPS location...", style = MaterialTheme.typography.labelLarge)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Use current GPS location", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            state.locationError?.let { errorMsg ->
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.amberBg,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = errorMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.amberText,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            // OpenFreeMap Preview Card
            item {
                OpenFreeMapPreviewCard(
                    pin = state.selectedPin,
                    storeContexts = state.storeContexts,
                )
            }

            // Search Area Input
            item {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::onQueryChanged,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            text = "Search area or pincode",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                        )
                    },
                    trailingIcon = {
                        when {
                            state.isSearching -> CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = scheme.primary,
                            )
                            state.query.isNotEmpty() -> IconButton(onClick = { viewModel.onQueryChanged("") }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    tint = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.cardSurface,
                        unfocusedContainerColor = colors.cardSurface,
                        focusedBorderColor = scheme.primary,
                        unfocusedBorderColor = scheme.outlineVariant,
                        cursorColor = scheme.primary,
                    ),
                )
            }

            if (state.suggestions.isNotEmpty()) {
                item {
                    Text(
                        text = "Matching localities",
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface,
                    )
                }
                items(state.suggestions, key = { it.placeId }) { suggestion ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                viewModel.selectSuggestion(suggestion, onResolved = onPinConfirmed)
                            },
                        color = colors.cardSurface,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, scheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .background(colors.savingsBg, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = suggestion.primaryText,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = suggestion.secondaryText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            } else if (state.hasSearchedQuery && !state.isSearching && state.query.trim().length >= PinPickerViewModel.MIN_QUERY_LENGTH) {
                item {
                    Text(
                        text = "No matching localities found — try a neighborhood name or 6-digit pincode.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }

            // Quick-select Indian Localities
            item {
                Text(
                    text = "Quick-select Indian localities",
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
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
                    color = if (isSelected) colors.savingsBg else colors.cardSurface,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) scheme.primary else scheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .background(
                                    color = if (isSelected) {
                                        scheme.primary
                                    } else {
                                        if (colors.isDark) scheme.surfaceContainerHigh else colors.nestedSurface
                                    },
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.Check else Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = if (isSelected) scheme.onPrimary else scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = scheme.onSurface,
                                )
                                Surface(
                                    color = if (isSelected) {
                                        colors.cardSurface
                                    } else {
                                        if (colors.isDark) scheme.surfaceContainerHigh else colors.nestedSurface
                                    },
                                    border = if (isSelected) BorderStroke(1.dp, scheme.outlineVariant) else null,
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = preset.pincode,
                                        style = BotanicalMonoStyle,
                                        color = scheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Text(
                                text = preset.formattedAddress,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Active Store ETAs strip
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
}

@Composable
private fun SelectedPinBanner(pin: DeliveryPin) {
    val colors = SmartSaverTheme.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.pinHeroSurface,
        shape = RoundedCornerShape(20.dp),
        shadowElevation = if (colors.isDark) 0.dp else 1.dp,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(colors.pinHeroIconBg, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = null,
                    tint = colors.pinHeroContent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Delivering to ${pin.label} (${pin.pincode})",
                    style = MaterialTheme.typography.titleMedium.tabularNums(),
                    color = colors.pinHeroContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = pin.formattedAddress,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.pinHeroContent.copy(alpha = 0.9f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun OpenFreeMapPreviewCard(
    pin: DeliveryPin,
    storeContexts: Map<PlatformId, StoreContext>,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.cardSurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant),
        shadowElevation = if (colors.isDark) 0.dp else 1.dp,
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(144.dp)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(colors.mapBackground),
            ) {
                val pinDotColor = scheme.primary
                val pinCenterColor = if (colors.isDark) scheme.onPrimary else colors.cardSurface
                Canvas(modifier = Modifier.fillMaxSize()) {
                    for (i in 1..3) {
                        val y = size.height * i / 4f
                        drawLine(colors.mapGrid, Offset(0f, y), Offset(size.width, y), strokeWidth = 2f)
                    }
                    for (i in 1..4) {
                        val x = size.width * i / 5f
                        drawLine(colors.mapGrid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2f)
                    }
                    drawLine(
                        color = colors.mapRoad,
                        start = Offset(0f, size.height * 0.72f),
                        end = Offset(size.width, size.height * 0.25f),
                        strokeWidth = 14f,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = colors.mapRoad,
                        start = Offset(size.width * 0.23f, 0f),
                        end = Offset(size.width * 0.65f, size.height),
                        strokeWidth = 10f,
                        cap = StrokeCap.Round,
                    )
                    drawCircle(
                        color = pinDotColor.copy(alpha = if (colors.isDark) 0.22f else 0.18f),
                        radius = 44f,
                        center = center,
                    )
                    drawCircle(
                        color = pinDotColor,
                        radius = 16f,
                        center = center,
                    )
                    drawCircle(
                        color = pinCenterColor,
                        radius = 6f,
                        center = center,
                    )
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    color = colors.cardSurface,
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = "OpenFreeMap preview",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                    color = colors.mapCoordBg,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    val coords = String.format(Locale.US, "%.4f, %.4f", pin.lat, pin.lng)
                    Text(
                        text = coords,
                        style = BotanicalMonoStyle,
                        color = colors.mapCoordText,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${storeContexts.size.coerceAtLeast(4)} dark stores active nearby",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    text = pin.city,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.primary,
                )
            }
        }
    }
}

@SuppressLint("MissingPermission")
private suspend fun fetchCurrentDeviceLocation(context: Context): Location? {
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.PASSIVE_PROVIDER,
    ).filter { provider ->
        runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)
    }
    if (providers.isEmpty()) return null

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        for (provider in providers.filter { it != LocationManager.PASSIVE_PROVIDER }) {
            val fresh = withTimeoutOrNull(7_000L) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    runCatching {
                        locationManager.getCurrentLocation(
                            provider,
                            signal,
                            ContextCompat.getMainExecutor(context),
                        ) { loc ->
                            if (cont.isActive) cont.resume(loc)
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
            if (fresh != null) return fresh
        }
    }

    return providers.mapNotNull { provider ->
        runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull()
    }.maxByOrNull { it.time }
}

private suspend fun reverseGeocodeWithAndroidGeocoder(
    context: Context,
    lat: Double,
    lng: Double,
): DeliveryPin? = withContext(Dispatchers.IO) {
    if (!Geocoder.isPresent()) return@withContext null
    runCatching {
        val geocoder = Geocoder(context, Locale("en", "IN"))
        @Suppress("DEPRECATION")
        val addr = geocoder.getFromLocation(lat, lng, 1)?.firstOrNull() ?: return@runCatching null
        val label = listOfNotNull(addr.subLocality, addr.thoroughfare, addr.featureName, addr.locality)
            .firstOrNull { !it.isNullOrBlank() }
            ?: "Current Location"
        val city = addr.locality ?: addr.subAdminArea ?: addr.adminArea ?: "India"
        val postcode = addr.postalCode.orEmpty()
        val formatted = (0..addr.maxAddressLineIndex)
            .mapNotNull { idx -> addr.getAddressLine(idx)?.takeIf { it.isNotBlank() } }
            .joinToString(", ")
            .ifBlank { listOfNotNull(label, city, postcode.takeIf { it.isNotBlank() }).joinToString(", ") }
        DeliveryPin(
            addressId = "gps-${String.format(Locale.US, "%.4f_%.4f", lat, lng)}",
            label = label,
            lat = lat,
            lng = lng,
            pincode = postcode,
            formattedAddress = formatted,
            city = city,
        )
    }.getOrNull()
}
