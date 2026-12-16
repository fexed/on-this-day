package dev.fexed.onthisday

import android.os.Bundle
import android.graphics.Color
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import java.io.IOException
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient

private const val MAP_STYLE = """{"version":8,"sources":{"osm":{"type":"raster","tiles":["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],"tileSize":256,"maxzoom":19}},"layers":[{"id":"osm","type":"raster","source":"osm"}]}"""

@Composable
internal fun HistoryMapDialog(
    dailyEvents: DailyEvents,
    history: List<HistoryItem>?,
    onRetryEvents: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val uriHandler = LocalUriHandler.current
    val resolver = remember { HistoryMapCoordinates() }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var mapRetry by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<CoordinateResult?>(null) }
    var chosen by remember { mutableStateOf<List<LocatedEvent>>(emptyList()) }
    var mapFailed by remember { mutableStateOf(false) }
    val connectivity = remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    var networkUnavailable by remember { mutableStateOf(false) }
    DisposableEffect(connectivity) {
        val handler = Handler(Looper.getMainLooper())
        val active = AtomicBoolean(true)
        fun update() {
            handler.post {
                if (active.get()) {
                    val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
                    networkUnavailable = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true
                }
            }
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = update()
            override fun onLost(network: Network) = update()
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = update()
        }
        connectivity.registerDefaultNetworkCallback(callback)
        update()
        onDispose {
            active.set(false)
            connectivity.unregisterNetworkCallback(callback)
        }
    }
    val events = remember(showHistory, dailyEvents, history) {
        if (showHistory) history?.mapIndexed { index, item ->
            val daily = dailyEvents as? DailyEvents.Available
            val matched = daily?.events?.firstOrNull {
                it.year == item.year && it.text == item.text &&
                    EventPicker.eventId(daily.date, it) == item.id
            }
            MapEvent(
                "$index-${item.sentAt}", item.year, item.text, item.url,
                (listOf(item.url) + item.articleUrls +
                    matched?.pages.orEmpty().mapNotNull { it.contentUrls?.desktop?.page })
                    .mapNotNull(ImageMetadata::articleTitle).distinct(),
                historyEventDate(item, ZoneId.systemDefault())
            )
        } else (dailyEvents as? DailyEvents.Available)?.let { daily ->
            daily.events.mapIndexed { index, event ->
                MapEvent(
                    index.toString(), event.year, event.text, EventPicker.urlFor(daily.date, event),
                    event.pages.mapNotNull { it.contentUrls?.desktop?.page }
                        .mapNotNull(ImageMetadata::articleTitle).distinct(),
                    daily.date
                )
            }
        }
    }
    LaunchedEffect(events, retry) {
        chosen = emptyList()
        result = null
        if (events != null) result = resolver.resolve(events)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 40.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.history_map_title), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.history_map_close)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !showHistory, onClick = { showHistory = false }, label = {
                        Text(stringResource(R.string.history_map_today))
                    })
                    FilterChip(selected = showHistory, onClick = { showHistory = true }, label = {
                        Text(stringResource(R.string.history_map_history))
                    })
                }
                Text(stringResource(R.string.history_map_explanation), style = MaterialTheme.typography.bodySmall)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    key(mapRetry) {
                        HistoryMapView(
                            locations = result?.events.orEmpty(),
                            onChoose = { chosen = it },
                            onFailure = { mapFailed = true }
                        )
                    }
                }
                TextButton(onClick = { uriHandler.openUri("https://www.openstreetmap.org/copyright") }) {
                    Text(stringResource(R.string.history_map_attribution), style = MaterialTheme.typography.bodySmall)
                }
                if (mapFailed || networkUnavailable) {
                    Text(stringResource(R.string.history_map_tile_error), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { mapFailed = false; mapRetry++ }) {
                        Text(stringResource(R.string.history_map_retry))
                    }
                }
                when {
                    events == null && dailyEvents == DailyEvents.Unavailable && !showHistory -> {
                        Text(stringResource(R.string.history_map_feed_error))
                        TextButton(onClick = onRetryEvents) { Text(stringResource(R.string.history_map_retry)) }
                    }
                    events == null || result == null -> CircularProgressIndicator()
                    result!!.failed -> {
                        Text(stringResource(R.string.history_map_lookup_error), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { retry++ }) { Text(stringResource(R.string.history_map_retry)) }
                    }
                    result!!.events.isEmpty() -> Text(stringResource(R.string.history_map_empty))
                    else -> Text(
                        stringResource(R.string.history_map_coverage, result!!.events.size, events.size),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (showHistory) Text(
                    stringResource(R.string.history_map_history_coverage),
                    style = MaterialTheme.typography.bodySmall
                )
                if (result?.incomplete == true) {
                    Text(stringResource(R.string.history_map_lookup_limit), style = MaterialTheme.typography.bodySmall)
                }
                if (!result?.events.isNullOrEmpty()) {
                    TextButton(onClick = { chosen = result!!.events }) {
                        Text(stringResource(R.string.history_map_show_events))
                    }
                }
            }
        }
    }
    if (chosen.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { chosen = emptyList() },
            title = { Text(stringResource(R.string.history_map_events_title)) },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(chosen, key = { it.event.key }) { located ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(
                                formattedEventDate(located.event.date, located.event.year, locale),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(located.event.text, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                stringResource(R.string.history_map_related, located.location.title),
                                style = MaterialTheme.typography.bodySmall
                            )
                            TextButton(onClick = { uriHandler.openUri(located.event.eventUrl) }) {
                                Text(stringResource(R.string.history_map_open_article))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { chosen = emptyList() }) { Text(stringResource(R.string.history_map_close)) }
            }
        )
    }
}

@Composable
private fun HistoryMapView(
    locations: List<LocatedEvent>,
    onChoose: (List<LocatedEvent>) -> Unit,
    onFailure: () -> Unit
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var camera by rememberSaveable { mutableStateOf<CameraPosition?>(null) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    val active = remember { AtomicBoolean(true) }
    val mapView = remember(context) {
        MapLibre.getInstance(context)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .setPrefetchZoomDelta(0)
            .attributionEnabled(false)
            .logoEnabled(false)
        camera?.let { options.camera(it) }
        MapView(context, options).apply {
            onCreate(Bundle())
            addOnDidFailLoadingMapListener { onFailure() }
        }
    }
    DisposableEffect(mapView, owner) {
        active.set(true)
        run {
            val handler = Handler(Looper.getMainLooper())
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                try {
                    val response = chain.proceed(chain.request())
                    if (chain.request().url.host == "tile.openstreetmap.org" &&
                        !response.isSuccessful && response.code != 304
                    ) {
                        handler.post { if (active.get()) onFailure() }
                    }
                    if (chain.request().url.host == "tile.openstreetmap.org" &&
                        (response.code == 200 || response.code == 304)
                    ) tileCacheResponse(response, System.currentTimeMillis()) else response
                } catch (e: IOException) {
                    if (chain.request().url.host == "tile.openstreetmap.org" && !chain.call().isCanceled()) {
                        handler.post { if (active.get()) onFailure() }
                    }
                    throw e
                }
            }.build()
            HttpRequestUtil.setOkHttpClient(client)
        }
        mapView.getMapAsync { ready ->
            if (active.get()) {
                ready.addOnCameraIdleListener { camera = ready.cameraPosition }
                ready.setStyle(Style.Builder().fromJson(MAP_STYLE)) { style ->
                    if (!active.get()) return@setStyle
                    style.addSource(GeoJsonSource("events"))
                    style.addLayer(CircleLayer("event-markers", "events").apply {
                        setProperties(
                            circleRadius(7f), circleColor(Color.rgb(38, 101, 72)),
                            circleStrokeWidth(2f), circleStrokeColor(Color.WHITE)
                        )
                    })
                    map = ready
                }
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            active.set(false)
            owner.lifecycle.removeObserver(observer)
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
            HttpRequestUtil.setOkHttpClient(null)
        }
    }
    DisposableEffect(map, locations) {
        val ready = map
        val groups = locations.groupBy { it.location.latitude to it.location.longitude }.entries.toList()
        val features = groups.mapIndexed { index, (coordinate, _) ->
            Feature.fromGeometry(Point.fromLngLat(coordinate.second, coordinate.first)).apply {
                addNumberProperty("group", index)
            }
        }
        ready?.style?.getSourceAs<GeoJsonSource>("events")?.setGeoJson(FeatureCollection.fromFeatures(features))
        val listener = MapLibreMap.OnMapClickListener { position ->
            val point = ready!!.projection.toScreenLocation(position)
            val radius = 24 * context.resources.displayMetrics.density
            val rect = RectF(point.x - radius, point.y - radius, point.x + radius, point.y + radius)
            val selected = ready.queryRenderedFeatures(rect, "event-markers")
                .mapNotNull { it.getNumberProperty("group")?.toInt()?.let(groups::getOrNull) }
                .flatMap { it.value }.distinctBy { it.event.key }
            if (selected.isNotEmpty()) onChoose(selected)
            selected.isNotEmpty()
        }
        ready?.addOnMapClickListener(listener)
        onDispose { ready?.removeOnMapClickListener(listener) }
    }
    AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
}
