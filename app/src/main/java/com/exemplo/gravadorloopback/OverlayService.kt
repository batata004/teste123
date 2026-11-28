package com.exemplo.gravadorloopback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

/** Botão flutuante arrastável que liga/desliga a gravação. */
class OverlayService : Service() {

    companion object {
        const val ACTION_FECHAR = "com.exemplo.gravadorloopback.FECHAR"
        private const val CANAL = "botao"
    }

    private lateinit var wm: WindowManager
    private var botao: TextView? = null
    private val tamanho by lazy { (64 * resources.displayMetrics.density).toInt() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_FECHAR) {
            if (RecorderService.gravando || RecorderService.projecaoAtiva) {
                // Salva a gravação em andamento (se houver) e libera a autorização de captura
                startService(
                    Intent(this, RecorderService::class.java)
                        .setAction(RecorderService.ACTION_ENCERRAR)
                )
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        iniciarForeground()
        if (botao == null) criarBotao()
        return START_NOT_STICKY
    }

    private fun iniciarForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CANAL, "Botão flutuante", NotificationManager.IMPORTANCE_LOW)
        )
        val pi = PendingIntent.getService(
            this, 0,
            Intent(this, OverlayService::class.java).setAction(ACTION_FECHAR),
            PendingIntent.FLAG_IMMUTABLE
        )
        val fechar = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
            "Fechar botão", pi
        ).build()
        val notificacao = Notification.Builder(this, CANAL)
            .setContentTitle("Gravador Loopback")
            .setContentText("Botão flutuante ativo")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .addAction(fechar)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(2, notificacao, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(2, notificacao)
        }
    }

    private fun criarBotao() {
        val prefs = getSharedPreferences("gravador", MODE_PRIVATE)
        val dm = resources.displayMetrics

        val lp = WindowManager.LayoutParams(
            tamanho, tamanho,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("pos_x", dm.widthPixels - tamanho - 32)
            y = prefs.getInt("pos_y", dm.heightPixels / 3)
        }

        val v = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
        }
        botao = v
        configurarToque(v, lp)
        atualizarVisual(RecorderService.gravando)
        wm.addView(v, lp)

        RecorderService.ouvinte = { gravando, _ -> atualizarVisual(gravando) }
    }

    private fun atualizarVisual(gravando: Boolean) {
        val v = botao ?: return
        v.text = if (gravando) "■" else "REC"
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (gravando) Color.parseColor("#E6D32F2F") else Color.parseColor("#E6444444"))
            setStroke(3, Color.WHITE)
        }
    }

    private fun configurarToque(v: View, lp: WindowManager.LayoutParams) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        val dm = resources.displayMetrics
        var iniX = 0
        var iniY = 0
        var toqueX = 0f
        var toqueY = 0f
        var arrastando = false

        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    iniX = lp.x
                    iniY = lp.y
                    toqueX = e.rawX
                    toqueY = e.rawY
                    arrastando = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - toqueX
                    val dy = e.rawY - toqueY
                    if (!arrastando && (abs(dx) > slop || abs(dy) > slop)) arrastando = true
                    if (arrastando) {
                        lp.x = (iniX + dx.toInt()).coerceIn(0, dm.widthPixels - tamanho)
                        lp.y = (iniY + dy.toInt()).coerceIn(0, dm.heightPixels - tamanho)
                        wm.updateViewLayout(v, lp)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (arrastando) {
                        getSharedPreferences("gravador", MODE_PRIVATE).edit()
                            .putInt("pos_x", lp.x)
                            .putInt("pos_y", lp.y)
                            .apply()
                    } else {
                        aoTocar()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun aoTocar() {
        when {
            // Gravando: para e salva
            RecorderService.gravando -> startService(
                Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_STOP)
            )
            // Autorização ainda ativa: grava de novo sem pedir permissão
            RecorderService.projecaoAtiva -> startService(
                Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_START)
            )
            // Primeira gravação da sessão: pede a autorização ao Android
            else -> startActivity(
                Intent(this, CapturaActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    override fun onDestroy() {
        botao?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        botao = null
        RecorderService.ouvinte = null
        super.onDestroy()
    }
}
