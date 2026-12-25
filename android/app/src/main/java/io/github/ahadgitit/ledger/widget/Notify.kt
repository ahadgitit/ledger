package io.github.ahadgitit.ledger.widget

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import io.github.ahadgitit.ledger.AddActivity
import io.github.ahadgitit.ledger.R
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.Store
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

object Notify {
    const val CHANNEL = "remind"
    /** Only when today has no entry yet. */
    suspend fun evening(c: Context, s: Store) {
        val b = withTimeoutOrNull(5000) { s.book.first { it != null } } ?: return
        if (b.all.any { it.day == todayNum() }) return
        val go = PendingIntent.getActivity(c, 7, AddActivity.intent(c), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        c.getSystemService(NotificationManager::class.java).notify(1, Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_mark).setContentTitle("Nothing logged today").setContentText("Tap to add what you spent.").setContentIntent(go).setAutoCancel(true).setColor(0xFF4C90F0.toInt()).build())
    }
}
