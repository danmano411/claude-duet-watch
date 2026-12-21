package app.duetwatch.wear.tile

import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService

/** Phone published new state (filtered to PATH_STATE in the manifest): redraw the tile. */
class PhoneStateListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        TileService.getUpdater(this).requestUpdate(LatestMessageTileService::class.java)
    }
}
