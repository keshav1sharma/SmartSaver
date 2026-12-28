package com.smartsaver.android.features.address

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartsaver.android.ui.theme.BotanicalMonoStyle
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.core.connectors.DeliveryPin
import java.util.Locale

private const val MAP_CENTER_PREFIX = "ssmap:"
private const val DEFAULT_MAP_ZOOM = 15

@Composable
fun InteractiveMapCard(
    pin: DeliveryPin,
    storeCount: Int,
    isResolvingPin: Boolean,
    onDropPin: (lat: Double, lng: Double) -> Unit,
    onExpandMap: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    var centerLat by remember(pin.addressId) { mutableDoubleStateOf(pin.lat) }
    var centerLng by remember(pin.addressId) { mutableDoubleStateOf(pin.lng) }
    var hasMoved by remember(pin.addressId) { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(pin.lat, pin.lng) {
        centerLat = pin.lat
        centerLng = pin.lng
        hasMoved = false
        webViewRef?.evaluateJavascript(
            String.format(
                Locale.US,
                "window.__ssSetCenter && window.__ssSetCenter(%f, %f, %d);",
                pin.lat,
                pin.lng,
                DEFAULT_MAP_ZOOM,
            ),
            null,
        )
    }

    LaunchedEffect(colors.isDark, webViewRef) {
        val styleUrl = if (colors.isDark) {
            "https://tiles.openfreemap.org/styles/dark"
        } else {
            "https://tiles.openfreemap.org/styles/liberty"
        }
        webViewRef?.evaluateJavascript(
            "window.__ssSetStyle && window.__ssSetStyle('$styleUrl', ${colors.isDark});",
            null,
        )
    }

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
                    .height(220.dp)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(colors.mapBackground),
            ) {
                OpenFreeMapWebView(
                    initialLat = pin.lat,
                    initialLng = pin.lng,
                    initialZoom = DEFAULT_MAP_ZOOM,
                    isDark = colors.isDark,
                    allowParentScrollInterception = true,
                    modifier = Modifier.fillMaxSize(),
                    onWebViewReady = { webViewRef = it },
                    onCenterChanged = { lat, lng ->
                        centerLat = lat
                        centerLng = lng
                        hasMoved = distanceMeters(pin.lat, pin.lng, lat, lng) > 25.0
                    },
                )

                CenterPinOverlay(modifier = Modifier.align(Alignment.Center))

                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    color = colors.cardSurface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    shape = RoundedCornerShape(8.dp),
                    shadowElevation = if (colors.isDark) 0.dp else 2.dp,
                ) {
                    Text(
                        text = if (hasMoved) "Tap \"Drop pin\" to use this spot" else "Drag or tap map to adjust pin",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    color = colors.cardSurface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    shape = CircleShape,
                    shadowElevation = if (colors.isDark) 0.dp else 2.dp,
                ) {
                    IconButton(
                        onClick = onExpandMap,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = "Expand map",
                            tint = scheme.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${storeCount.coerceAtLeast(4)} dark stores active nearby",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = pin.city,
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.primary,
                        )
                        Surface(
                            color = colors.mapCoordBg,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.4f, %.4f", centerLat, centerLng),
                                style = BotanicalMonoStyle,
                                color = colors.mapCoordText,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        readCurrentMapCenter(
                            webView = webViewRef,
                            fallbackLat = centerLat,
                            fallbackLng = centerLng,
                            onResult = onDropPin,
                        )
                    },
                    enabled = !isResolvingPin,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (hasMoved) scheme.primary else scheme.secondaryContainer,
                        contentColor = if (hasMoved) scheme.onPrimary else scheme.onSecondaryContainer,
                    ),
                ) {
                    if (isResolvingPin) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = if (hasMoved) scheme.onPrimary else scheme.onSecondaryContainer,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (hasMoved) "Drop pin" else "Set pin",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FullScreenMapPickerDialog(
    initialPin: DeliveryPin,
    isResolvingPin: Boolean,
    onDismiss: () -> Unit,
    onRequestGpsRecenter: () -> Unit,
    onConfirmPin: (lat: Double, lng: Double) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    var centerLat by remember(initialPin.lat, initialPin.lng) { mutableDoubleStateOf(initialPin.lat) }
    var centerLng by remember(initialPin.lat, initialPin.lng) { mutableDoubleStateOf(initialPin.lng) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(initialPin.lat, initialPin.lng) {
        centerLat = initialPin.lat
        centerLng = initialPin.lng
        webViewRef?.evaluateJavascript(
            String.format(
                Locale.US,
                "window.__ssSetCenter && window.__ssSetCenter(%f, %f, %d);",
                initialPin.lat,
                initialPin.lng,
                17,
            ),
            null,
        )
    }

    LaunchedEffect(colors.isDark, webViewRef) {
        val styleUrl = if (colors.isDark) {
            "https://tiles.openfreemap.org/styles/dark"
        } else {
            "https://tiles.openfreemap.org/styles/liberty"
        }
        webViewRef?.evaluateJavascript(
            "window.__ssSetStyle && window.__ssSetStyle('$styleUrl', ${colors.isDark});",
            null,
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.mapBackground),
        ) {
            OpenFreeMapWebView(
                initialLat = initialPin.lat,
                initialLng = initialPin.lng,
                initialZoom = 17,
                isDark = colors.isDark,
                allowParentScrollInterception = false,
                modifier = Modifier.fillMaxSize(),
                onWebViewReady = { webViewRef = it },
                onCenterChanged = { lat, lng ->
                    centerLat = lat
                    centerLng = lng
                },
            )

            CenterPinOverlay(modifier = Modifier.align(Alignment.Center))

            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(14.dp),
                color = colors.cardSurface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, scheme.outlineVariant),
                shape = RoundedCornerShape(16.dp),
                shadowElevation = if (colors.isDark) 0.dp else 4.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close map",
                            tint = scheme.onSurface,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Move map to drop pin",
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = "Drag or tap anywhere to place the marker",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onRequestGpsRecenter) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = "Center on GPS",
                            tint = scheme.primary,
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(14.dp),
                color = colors.cardSurface,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                shape = RoundedCornerShape(20.dp),
                shadowElevation = if (colors.isDark) 0.dp else 6.dp,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Selected spot",
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                        )
                        Surface(
                            color = colors.mapCoordBg,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.5f, %.5f", centerLat, centerLng),
                                style = BotanicalMonoStyle,
                                color = colors.mapCoordText,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Button(
                        onClick = {
                            readCurrentMapCenter(
                                webView = webViewRef,
                                fallbackLat = centerLat,
                                fallbackLng = centerLng,
                                onResult = onConfirmPin,
                            )
                        },
                        enabled = !isResolvingPin,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.primary,
                            contentColor = scheme.onPrimary,
                        ),
                    ) {
                        if (isResolvingPin) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = scheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Finding address...", style = MaterialTheme.typography.labelLarge)
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Confirm pin location", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CenterPinOverlay(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(width = 16.dp, height = 7.dp)
                .background(Color.Black.copy(alpha = 0.28f), CircleShape),
        )
        Box(
            modifier = Modifier
                .size(44.dp)
                .offset(y = (-20).dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.LocationOn,
                contentDescription = "Selected pin position",
                tint = scheme.primary,
                modifier = Modifier.size(44.dp),
            )
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .offset(y = (-5).dp)
                    .background(scheme.onPrimary, CircleShape),
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun OpenFreeMapWebView(
    initialLat: Double,
    initialLng: Double,
    initialZoom: Int,
    isDark: Boolean,
    allowParentScrollInterception: Boolean,
    modifier: Modifier = Modifier,
    onWebViewReady: (WebView) -> Unit,
    onCenterChanged: (lat: Double, lng: Double) -> Unit,
) {
    var createdWebView by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            createdWebView?.apply {
                stopLoading()
                destroy()
            }
            createdWebView = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                settings.setSupportZoom(true)
                settings.builtInZoomControls = false
                settings.displayZoomControls = false
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = true
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                        val msg = consoleMessage?.message().orEmpty()
                        if (msg.startsWith(MAP_CENTER_PREFIX)) {
                            parseCoords(msg.removePrefix(MAP_CENTER_PREFIX))?.let { (lat, lng) ->
                                onCenterChanged(lat, lng)
                            }
                            return true
                        }
                        return super.onConsoleMessage(consoleMessage)
                    }
                }

                if (allowParentScrollInterception) {
                    setOnTouchListener { v, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                                v.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                v.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                        }
                        false
                    }
                }

                loadDataWithBaseURL(
                    "https://smartsaver.local/",
                    buildOpenFreeMapHtml(initialLat, initialLng, initialZoom, isDark),
                    "text/html",
                    "UTF-8",
                    null,
                )
                createdWebView = this
                onWebViewReady(this)
            }
        },
    )
}

private fun readCurrentMapCenter(
    webView: WebView?,
    fallbackLat: Double,
    fallbackLng: Double,
    onResult: (lat: Double, lng: Double) -> Unit,
) {
    if (webView == null) {
        onResult(fallbackLat, fallbackLng)
        return
    }
    webView.evaluateJavascript("window.__ssMapCenter ? window.__ssMapCenter() : '';") { raw ->
        val cleaned = raw?.trim()?.trim('"').orEmpty()
        val parsed = parseCoords(cleaned)
        if (parsed != null) {
            onResult(parsed.first, parsed.second)
        } else {
            onResult(fallbackLat, fallbackLng)
        }
    }
}

private fun parseCoords(raw: String): Pair<Double, Double>? {
    val parts = raw.split(",")
    if (parts.size != 2) return null
    val lat = parts[0].trim().toDoubleOrNull() ?: return null
    val lng = parts[1].trim().toDoubleOrNull() ?: return null
    if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
    return lat to lng
}

private fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val r = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLng = Math.toRadians(lng2 - lng1)
    val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
        kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
        kotlin.math.sin(dLng / 2) * kotlin.math.sin(dLng / 2)
    return 2 * r * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
}

private fun buildOpenFreeMapHtml(lat: Double, lng: Double, zoom: Int, isDark: Boolean): String {
    val latStr = String.format(Locale.US, "%.6f", lat)
    val lngStr = String.format(Locale.US, "%.6f", lng)
    val bgHex = if (isDark) "#262B27" else "#D9E6DB"
    val fgHex = if (isDark) "#DFE4DE" else "#171D19"
    val attribBg = if (isDark) "rgba(23,29,25,0.82)" else "rgba(255,255,255,0.82)"
    val styleUrl = if (isDark) {
        "https://tiles.openfreemap.org/styles/dark"
    } else {
        "https://tiles.openfreemap.org/styles/liberty"
    }
    return """
        <!doctype html>
        <html>
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
          <link rel="stylesheet" href="https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.css" />
          <style>
            html, body, #map { margin: 0; padding: 0; width: 100%; height: 100%; background: $bgHex; }
            .maplibregl-ctrl-attrib { font-size: 9px !important; background: $attribBg !important; color: $fgHex !important; }
            .maplibregl-ctrl-attrib a { color: $fgHex !important; }
            .fallback {
              position: absolute; inset: 0; display: flex; align-items: center; justify-content: center;
              font-family: sans-serif; color: $fgHex; font-size: 13px; text-align: center; padding: 16px;
            }
          </style>
        </head>
        <body>
          <div id="map"><div class="fallback">Loading OpenFreeMap...</div></div>
          <script src="https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.js"></script>
          <script>
            (function() {
              if (!window.maplibregl) {
                document.getElementById('map').innerHTML = '<div class="fallback">Map unavailable offline. Use search or GPS.</div>';
                return;
              }
              var currentStyle = '$styleUrl';
              var map = new maplibregl.Map({
                container: 'map',
                style: currentStyle,
                center: [$lngStr, $latStr],
                zoom: $zoom,
                attributionControl: false
              });
              map.addControl(new maplibregl.AttributionControl({ compact: true }), 'bottom-left');
              setTimeout(function() {
                var attrib = document.querySelector('.maplibregl-ctrl-attrib');
                if (attrib) { attrib.classList.remove('maplibregl-compact-show'); attrib.removeAttribute('open'); }
              }, 0);

              function reportCenter() {
                var c = map.getCenter();
                console.log('$MAP_CENTER_PREFIX' + c.lat.toFixed(6) + ',' + c.lng.toFixed(6));
              }

              map.on('load', function() { map.resize(); reportCenter(); });
              map.on('moveend', reportCenter);
              map.on('click', function(e) {
                map.easeTo({ center: e.lngLat, duration: 250 });
              });

              window.__ssMapCenter = function() {
                var c = map.getCenter();
                return c.lat.toFixed(6) + ',' + c.lng.toFixed(6);
              };
              window.__ssSetCenter = function(newLat, newLng, newZoom) {
                var c = map.getCenter();
                var dLat = Math.abs(c.lat - newLat);
                var dLng = Math.abs(c.lng - newLng);
                if (dLat > 0.0002 || dLng > 0.0002) {
                  map.flyTo({ center: [newLng, newLat], zoom: newZoom || map.getZoom(), essential: true });
                }
              };
              window.__ssSetStyle = function(nextStyle, dark) {
                if (nextStyle && nextStyle !== currentStyle) {
                  currentStyle = nextStyle;
                  map.setStyle(nextStyle);
                }
                document.getElementById('map').style.background = dark ? '#262B27' : '#D9E6DB';
              };
            })();
          </script>
        </body>
        </html>
    """.trimIndent()
}
