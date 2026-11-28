package com.gravadorloopback

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs

/**
 * Botão flutuante arrastável.
 * - Toque rápido: inicia / para e salva a gravação.
 * - Segurar mais de 1 s durante a gravação: aparece o X; ao soltar, cancela e descarta.
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_FECHAR = "com.gravadorloopback.FECHAR"
        private const val TEMPO_CANCELAR_MS = 1000L

        /** O botão flutuante está ativo (usado para manter a notificação única correta). */
        @Volatile var ativo = false
    }

    private lateinit var wm: WindowManager
    private var botao: BotaoView? = null
    private val tamanho by lazy { (64 * resources.displayMetrics.density).toInt() }

    private val handler = Handler(Looper.getMainLooper())
    private var aoSegurar: Runnable? = null
    private var cancelando = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_FECHAR) {
            ativo = false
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
        ativo = true
        iniciarForeground()
        if (botao == null) criarBotao()
        return START_NOT_STICKY
    }

    private fun iniciarForeground() {
        val notificacao = Notificacoes.construir(this, "Botão flutuante ativo")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(Notificacoes.ID, notificacao, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(Notificacoes.ID, notificacao)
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

        val v = BotaoView(this)
        botao = v
        configurarToque(v, lp)
        atualizarVisual(RecorderService.gravando)
        wm.addView(v, lp)

        RecorderService.ouvinte = { gravando, _ -> atualizarVisual(gravando) }
    }

    private fun atualizarVisual(gravando: Boolean) {
        // Enquanto o X está na tela (segurando), o visual não muda por baixo do dedo
        if (cancelando && gravando) return
        botao?.estado = if (gravando) BotaoView.Estado.GRAVANDO else BotaoView.Estado.PARADO
    }

    private fun pararEspera() {
        aoSegurar?.let { handler.removeCallbacks(it) }
        aoSegurar = null
    }

    private fun configurarToque(v: BotaoView, lp: WindowManager.LayoutParams) {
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
                    cancelando = false

                    // Só durante a gravação: segurar 1 s mostra o X (soltar = descartar)
                    if (RecorderService.gravando) {
                        val r = Runnable {
                            if (RecorderService.gravando && !arrastando) {
                                cancelando = true
                                v.estado = BotaoView.Estado.CANCELANDO
                                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            }
                        }
                        aoSegurar = r
                        handler.postDelayed(r, TEMPO_CANCELAR_MS)
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - toqueX
                    val dy = e.rawY - toqueY
                    if (!arrastando && (abs(dx) > slop || abs(dy) > slop)) {
                        // Arrastar cancela a espera e também desfaz o X, se já estava aparecendo
                        arrastando = true
                        pararEspera()
                        if (cancelando) {
                            cancelando = false
                            atualizarVisual(RecorderService.gravando)
                        }
                    }
                    if (arrastando) {
                        lp.x = (iniX + dx.toInt()).coerceIn(0, dm.widthPixels - tamanho)
                        lp.y = (iniY + dy.toInt()).coerceIn(0, dm.heightPixels - tamanho)
                        wm.updateViewLayout(v, lp)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    pararEspera()
                    val deveCancelar = cancelando
                    cancelando = false
                    when {
                        arrastando -> {
                            getSharedPreferences("gravador", MODE_PRIVATE).edit()
                                .putInt("pos_x", lp.x)
                                .putInt("pos_y", lp.y)
                                .apply()
                            atualizarVisual(RecorderService.gravando)
                        }
                        deveCancelar -> {
                            if (RecorderService.gravando) {
                                // Soltou depois de 1 s com o X na tela: descarta a gravação.
                                // O X continua na tela até a gravação ser descartada; aí o
                                // serviço avisa e o botão volta direto para o REC (sem mostrar STOP).
                                startService(
                                    Intent(this, RecorderService::class.java)
                                        .setAction(RecorderService.ACTION_CANCELAR)
                                )
                            } else {
                                // A gravação já tinha terminado enquanto você segurava
                                atualizarVisual(false)
                            }
                        }
                        else -> {
                            aoTocar()
                            atualizarVisual(RecorderService.gravando)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    // O sistema tomou o toque: não faz nada e restaura o visual
                    pararEspera()
                    cancelando = false
                    atualizarVisual(RecorderService.gravando)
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
        ativo = false
        pararEspera()
        botao?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        botao = null
        RecorderService.ouvinte = null
        super.onDestroy()
    }
}
