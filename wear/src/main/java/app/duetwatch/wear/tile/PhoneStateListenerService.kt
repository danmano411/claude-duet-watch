package app.duetwatch.wear.tile

import android.content.ComponentName
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import app.duetwatch.wear.complication.CountdownComplicationService
import app.duetwatch.wear.complication.EnergyScoreComplicationService
import app.duetwatch.wear.complication.SleepScoreComplicationService
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService

/** The phone published new state or scores (the manifest lets nothing else through): redraw what shows them. */
class PhoneStateListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        TileService.getUpdater(this).requestUpdate(LatestMessageTileService::class.java)
        for (source in listOf(CountdownComplicationService::class.java, SleepScoreComplicationService::class.java, EnergyScoreComplicationService::class.java)) {
            ComplicationDataSourceUpdateRequester.create(this, ComponentName(this, source)).requestUpdateAll()
        }
    }
}
