package com.meterpulse.app.data.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import com.meterpulse.app.domain.widget.WidgetRefresher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Non-blocking, debounced widget refresher backed by [GlanceAppWidgetManager].
 * Skips widget recomposition completely when no MeterPulse widget instances are placed on the
 * user's homescreen so DB mutations stay fast and crash-proof.
 */
@Singleton
class GlanceWidgetRefresher @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : WidgetRefresher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var pendingJob: Job? = null

    override fun requestRefresh() {
        synchronized(lock) {
            pendingJob?.cancel()
            pendingJob = scope.launch {
                delay(DEBOUNCE_MILLIS)
                refreshPlacedWidgetsNow()
            }
        }
    }

    suspend fun refreshPlacedWidgetsNow() {
        runCatching {
            MeterPulseGlanceWidget.bumpRefreshTrigger()
            val manager = GlanceAppWidgetManager(context)
            val ids = manager.getGlanceIds(MeterPulseGlanceWidget::class.java)
            if (ids.isNotEmpty()) {
                MeterPulseGlanceWidget().updateAll(context)
            }
        }
    }

    private companion object {
        const val DEBOUNCE_MILLIS = 300L
    }
}
