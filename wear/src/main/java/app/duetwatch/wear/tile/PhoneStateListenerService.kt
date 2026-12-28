package app.duetwatch.wear.tile

import android.content.ComponentName
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import app.duetwatch.wear.complication.CountdownComplicationService
import app.duetwatch.wear.complication.LatestMessageComplicationService
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService

/** Phone published new state (filtered to PATH_STATE in the manifest): redraw the tile and the complications. */
class PhoneStateListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        TileService.getUpdater(this).requestUpdate(LatestMessageTileService::class.java)
        for (source in listOf(CountdownComplicationService::class.java, LatestMessageComplicationService::class.java)) {
            ComplicationDataSourceUpdateRequester.create(this, ComponentName(this, source)).requestUpdateAll()
        }
    }
}
