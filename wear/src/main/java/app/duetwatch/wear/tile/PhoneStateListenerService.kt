package app.duetwatch.wear.tile

import android.content.ComponentName
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import app.duetwatch.wear.complication.CountdownComplicationService
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService

/** Phone published new state (filtered to PATH_STATE in the manifest): redraw the tile and the countdown. */
class PhoneStateListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        TileService.getUpdater(this).requestUpdate(LatestMessageTileService::class.java)
        ComplicationDataSourceUpdateRequester.create(this, ComponentName(this, CountdownComplicationService::class.java))
            .requestUpdateAll()
    }
}
