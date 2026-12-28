package de.drivetime.notifier.ui

import androidx.core.view.doOnLayout
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView

// Keep the same OSM source and download policy as the public release.
// A bare XYTileSource loses the concurrency, no-prefetch and user-agent policy.
internal val plannerTiles: OnlineTileSourceBase = TileSourceFactory.MAPNIK

internal fun createPlannerMap(
    context: android.content.Context,
    source: OnlineTileSourceBase = plannerTiles,
    transport: org.osmdroid.tileprovider.modules.TileDownloader? = null
) =
    GestureMap(context, PlannerTileProvider(context, source, transport ?: VisibleTileDownloader())).apply {
        setTileSource(source)
        setUseDataConnection(true)
        setMultiTouchControls(true)
        controller.setZoom(12.0)
        onResume()
    }

/** A posted Runnable is not a layout barrier. Fitting a zero-sized view yields NaN zoom. */
internal fun fitPlannerRoute(map: MapView, points: List<GeoPoint>) {
    if (points.size < 2 || map.tag === points) return
    map.tag = points
    map.doOnLayout {
        // A newer route may have arrived while the first layout was pending.
        if (map.tag !== points) return@doOnLayout
        if (map.width <= 0 || map.height <= 0) {
            map.tag = null
            return@doOnLayout
        }
        val border = minOf(72, (minOf(map.width, map.height) - 1) / 2)
        map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), false, border)
    }
}

// Claim the complete gesture, including the transition from two fingers to one.
internal class GestureMap(context: android.content.Context,
                          provider: org.osmdroid.tileprovider.MapTileProviderBase?) :
    MapView(context, provider) {
    constructor(context: android.content.Context) : this(context, null)

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        val end = event.actionMasked == android.view.MotionEvent.ACTION_UP ||
            event.actionMasked == android.view.MotionEvent.ACTION_CANCEL
        if (!end) parent?.requestDisallowInterceptTouchEvent(true)
        val handled = super.dispatchTouchEvent(event)
        if (end || !handled) parent?.requestDisallowInterceptTouchEvent(false)
        return handled
    }
}

internal class VisibleTileDownloader : org.osmdroid.tileprovider.modules.TileDownloader() {
    override fun downloadTile(index: Long, cache: org.osmdroid.tileprovider.modules.IFilesystemCache?,
                              source: OnlineTileSourceBase): android.graphics.drawable.Drawable? {
        val policy = source.tileSourcePolicy
        val agent = org.osmdroid.config.Configuration.getInstance().userAgentValue
        if (!policy.acceptsUserAgent(agent)) return null
        val connection = java.net.URL(source.getTileURLString(index)).openConnection() as javax.net.ssl.HttpsURLConnection
        return try {
            connection.connectTimeout = 4000
            connection.readTimeout = 6000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", agent)
            if (connection.responseCode != 200 || connection.contentType?.startsWith("image/") != true) return null
            val data = connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val block = ByteArray(8192)
                while (true) {
                    val count = input.read(block)
                    if (count < 0) break
                    if (out.size() + count > 2097152) return null
                    out.write(block, 0, count)
                }
                out.toByteArray()
            }
            val tile = source.getDrawable(data.inputStream()) ?: return null
            val expiry = policy.computeExpirationTime(connection, System.currentTimeMillis())
            cache?.saveFile(source, index, data.inputStream(), expiry)
            tile
        } catch (_: java.io.IOException) { null }
        finally { connection.disconnect() }
    }
}
