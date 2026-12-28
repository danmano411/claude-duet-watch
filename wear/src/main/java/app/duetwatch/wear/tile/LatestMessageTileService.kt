package app.duetwatch.wear.tile

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.text.format.DateFormat
import android.util.Log
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ActionBuilders.AndroidStringExtra
import androidx.wear.protolayout.LayoutElementBuilders.Column
import androidx.wear.protolayout.LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE
import androidx.wear.protolayout.ResourceBuilders.AndroidImageResourceByResId
import androidx.wear.protolayout.ResourceBuilders.ImageResource
import androidx.wear.protolayout.TimelineBuilders.Timeline
import androidx.wear.protolayout.material3.ColorScheme
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.icon
import androidx.wear.protolayout.material3.iconEdgeButton
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.modifiers.LayoutModifier
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.modifiers.contentDescription
import androidx.wear.protolayout.types.LayoutColor
import androidx.wear.protolayout.types.LayoutString
import androidx.concurrent.futures.CallbackToFutureAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import androidx.wear.protolayout.ResourceBuilders.Resources
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.toPhoneState
import app.duetwatch.wear.EXTRA_ROUTE
import app.duetwatch.wear.MainActivity
import app.duetwatch.wear.R
import app.duetwatch.wear.ROUTE_CONVERSATION
import app.duetwatch.wear.blockRoute
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.tasks.await

private const val TAG = "DuetTile"
private const val BLACK = 0xFF000000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
private const val GRAY = 0xFFA0A0A0.toInt()
private const val ACCENT = 0xFFD97757.toInt()
private const val TEXT_LINES = 3
private const val MIC_ID = "mic"
private const val RESOURCES_VERSION = "1"

/**
 * Latest message from Duet plus a mic button. Reads the phone's state DataItem on each request;
 * [PhoneStateListenerService] asks for a new request whenever the phone publishes.
 * Plain TileService with a resources bundle (not Material3TileService, which returns an empty one and
 * so shows no icons on renderers without inline-resource support).
 */
class LatestMessageTileService : TileService() {
    private val colors = ColorScheme(
        primary = LayoutColor(ACCENT),
        onPrimary = LayoutColor(BLACK),
        background = LayoutColor(BLACK),
        onBackground = LayoutColor(WHITE),
        onSurface = LayoutColor(WHITE),
        onSurfaceVariant = LayoutColor(GRAY),
    )

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { completer ->
            scope.launch {
                try {
                    completer.set(buildTile(requestParams))
                } catch (e: Exception) {
                    completer.setException(e)
                }
            }
            "latest message tile"
        }

    private suspend fun buildTile(requestParams: RequestBuilders.TileRequest): TileBuilders.Tile {
        val read = readState()
        val line = tileLine(read.getOrNull(), readFailed = read.isFailure, is24Hour = DateFormat.is24HourFormat(this))
        val layout = materialScope(this@LatestMessageTileService, requestParams.deviceConfiguration, false, colors) {
            val toText = clickable(launch(line.schedule?.let { blockRoute(it.messageId, "schedule", it.nth) } ?: ROUTE_CONVERSATION))
            val toVoice = clickable(launch(null))
            primaryLayout(
                mainSlot = {
                    fun row(words: String, color: Int, lines: Int) = text(
                        LayoutString(words),
                        modifier = LayoutModifier.clickable(toText),
                        typography = Typography.BODY_LARGE,
                        color = LayoutColor(color),
                        maxLines = lines,
                        overflow = TEXT_OVERFLOW_ELLIPSIZE,
                    )
                    val color = if (line.notice) GRAY else WHITE
                    val text = row(line.text, color, TEXT_LINES)
                    line.place?.let { Column.Builder().addContent(text).addContent(row(it, GRAY, 1)).build() } ?: text
                },
                bottomSlot = { iconEdgeButton(onClick = toVoice, modifier = LayoutModifier.contentDescription("Ask Duet")) { icon(MIC_ID) } },
            )
        }
        val tile = TileBuilders.Tile.Builder()
        line.until?.let { tile.setFreshnessIntervalMillis(Duration.between(Instant.now(), it).toMillis().coerceAtLeast(1)) }
        return tile
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(Timeline.fromLayoutElement(layout))
            .build()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<Resources> {
        val mic = ImageResource.Builder()
            .setAndroidResourceByResId(AndroidImageResourceByResId.Builder().setResourceId(R.drawable.ic_mic).build())
            .build()
        val resources = Resources.Builder().setVersion(RESOURCES_VERSION).addIdToImageMapping(MIC_ID, mic).build()
        return CallbackToFutureAdapter.getFuture { it.set(resources) }
    }

    private fun launch(route: String?): ActionBuilders.Action {
        val extras = if (route == null) emptyMap() else mapOf(EXTRA_ROUTE to AndroidStringExtra.Builder().setValue(route).build())
        return ActionBuilders.launchAction(ComponentName(this, MainActivity::class.java), extras)
    }
}

/** The phone's state item. Success(null): the phone never wrote it. Failure: the Wearable API could not be read. */
internal suspend fun Context.readState(): Result<PhoneState?> = readItem(Protocol.PATH_STATE) { it.toPhoneState() }

internal suspend fun <T> Context.readItem(path: String, read: (DataMap) -> T): Result<T?> = try {
    val items = Wearable.getDataClient(this).getDataItems(Uri.parse("wear://*$path")).await()
    try {
        Result.success(items.firstOrNull()?.let { read(DataMapItem.fromDataItem(it).dataMap) })
    } finally {
        items.release()
    }
} catch (e: Exception) {
    Log.w(TAG, "state read failed: ${e.javaClass.simpleName}")
    Result.failure(e)
}
