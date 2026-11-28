package com.exemplo.gravadorloopback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon

/**
 * Notificação única do app. O botão flutuante e a gravação usam o MESMO id,
 * então o Android mostra uma só notificação (sempre com a ação "Fechar botão").
 */
object Notificacoes {
    const val ID = 2
    private const val CANAL = "gravador"

    fun construir(ctx: Context, texto: String): Notification {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CANAL, "Gravador Loopback", NotificationManager.IMPORTANCE_LOW)
        )
        val pi = PendingIntent.getService(
            ctx, 0,
            Intent(ctx, OverlayService::class.java).setAction(OverlayService.ACTION_FECHAR),
            PendingIntent.FLAG_IMMUTABLE
        )
        val fechar = Notification.Action.Builder(
            Icon.createWithResource(ctx, android.R.drawable.ic_menu_close_clear_cancel),
            "Fechar botão", pi
        ).build()
        return Notification.Builder(ctx, CANAL)
            .setContentTitle("Gravador Loopback")
            .setContentText(texto)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .addAction(fechar)
            .build()
    }

    fun atualizar(ctx: Context, texto: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(ID, construir(ctx, texto))
    }
}
