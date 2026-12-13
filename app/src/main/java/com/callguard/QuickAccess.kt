package com.callguard

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.service.quicksettings.*
import android.widget.RemoteViews

class GuardWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(ctx.packageName,R.layout.guard_widget)
        val policy = CallPolicy(ctx)
        val enabled = policy.isEnabled()
        views.setTextViewText(R.id.guard_label,if (policy.lockEnabled()) "Abrir CallGuard" else if(enabled) "CallGuard · Encendido" else "CallGuard · Apagado")
        views.setOnClickPendingIntent(R.id.guard_label, PendingIntent.getActivity(ctx,0,
            Intent(ctx,MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        manager.updateAppWidget(ids,views)
    }
    companion object {
        fun refresh(ctx: Context) {
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = manager.getAppWidgetIds(ComponentName(ctx,GuardWidget::class.java))
            if (ids.isNotEmpty()) GuardWidget().onUpdate(ctx,manager,ids)
            TileService.requestListeningState(ctx,ComponentName(ctx,GuardTile::class.java))
        }
    }
}

class GuardTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val policy = CallPolicy(this)
        qsTile?.apply {
            state = if (policy.lockEnabled()) Tile.STATE_UNAVAILABLE else if (policy.isEnabled()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = if (policy.lockEnabled()) "Abre CallGuard" else "Interruptor general"
            updateTile()
        }
    }
    override fun onClick() {
        super.onClick()
        unlockAndRun {
            val policy = CallPolicy(this)
            if (!policy.lockEnabled()) {
                policy.setEnabled(!policy.isEnabled())
                if (!policy.isEnabled()) policy.resume()
            }
            onStartListening()
        }
    }
}
