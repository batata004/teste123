package com.exemplo.gravadorloopback

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.provider.MediaStore
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecorderService : Service() {

    companion object {
        const val ACTION_START = "com.exemplo.gravadorloopback.START"
        const val ACTION_STOP = "com.exemplo.gravadorloopback.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CANAL = "gravacao"

        @Volatile var gravando = false
        @Volatile var ouvinte: ((Boolean, String?) -> Unit)? = null
    }

    private val CANAIS = 2

    // Taxa de amostragem usada na gravação (definida a partir da taxa nativa do aparelho)
    private var taxa = 48000

    private val main = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var thread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> iniciar(intent)
            ACTION_STOP -> {
                gravando = false
                if (thread == null) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    /** Taxa nativa de saída do aparelho (a do mixer de áudio do Android). */
    private fun taxaNativa(): Int {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        return am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
    }

    private fun iniciar(intent: Intent) {
        if (gravando) return

        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CANAL, "Gravação", NotificationManager.IMPORTANCE_LOW)
        )
        val notificacao = Notification.Builder(this, CANAL)
            .setContentTitle("Gravando áudio interno")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
        // Precisa estar em primeiro plano ANTES de obter a MediaProjection
        startForeground(3, notificacao, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)

        val code = intent.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED)
        @Suppress("DEPRECATION")
        val dados = intent.getParcelableExtra<Intent>(EXTRA_DATA)
        if (dados == null) {
            falhar("Sem dados de captura")
            return
        }

        try {
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = mpm.getMediaProjection(code, dados)
            proj.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    gravando = false
                }
            }, main)
            projection = proj

            val cfg = AudioPlaybackCaptureConfiguration.Builder(proj)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()

            // Tenta a taxa nativa primeiro; se falhar, cai para 48000 e depois 44100
            var rec: AudioRecord? = null
            var tamanhoBuf = 0
            for (t in listOf(taxaNativa(), 48000, 44100).distinct()) {
                try {
                    val formato = AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(t)
                        .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                        .build()
                    val minBuf = AudioRecord.getMinBufferSize(
                        t, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT
                    )
                    // Buffer interno de ~3 s: a thread de gravação roda em prioridade baixa
                    // e mesmo assim não perde amostras
                    val tb = maxOf(minBuf * 2, t * CANAIS * 2 * 3)
                    val r = AudioRecord.Builder()
                        .setAudioFormat(formato)
                        .setBufferSizeInBytes(tb)
                        .setAudioPlaybackCaptureConfig(cfg)
                        .build()
                    if (r.state == AudioRecord.STATE_INITIALIZED) {
                        rec = r
                        tamanhoBuf = tb
                        taxa = t
                        break
                    } else {
                        r.release()
                    }
                } catch (_: Exception) {
                }
            }

            if (rec == null) {
                falhar("Não foi possível inicializar a captura de áudio")
                return
            }

            gravando = true
            rec.startRecording()
            thread = Thread { gravar(rec, tamanhoBuf) }.also { it.start() }
            ouvinte?.invoke(true, null)
        } catch (e: Exception) {
            falhar("Erro: ${e.message}")
        }
    }

    private fun gravar(rec: AudioRecord, tamanhoBuf: Int) {
        // Prioridade baixa: não compete com o app de síntese/MIDI por CPU
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        val tmp = File(cacheDir, "temp.pcm")
        var total = 0L
        try {
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(65536)
                while (gravando) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) {
                        out.write(buf, 0, n)
                        total += n
                    } else if (n < 0) {
                        break
                    }
                }
            }
        } catch (_: Exception) {
        }

        try { rec.stop() } catch (_: Exception) {}
        rec.release()
        projection?.stop()
        projection = null
        gravando = false

        val nome = try { salvar(tmp, total) } catch (_: Exception) { null }
        tmp.delete()
        thread = null

        main.post {
            Toast.makeText(
                this,
                if (nome != null) "Salvo: $nome ($taxa Hz)" else "Nada gravado (sem áudio capturável)",
                Toast.LENGTH_LONG
            ).show()
            ouvinte?.invoke(false, nome)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun salvar(tmp: File, tamanho: Long): String? {
        if (tamanho == 0L) return null

        val prefs = getSharedPreferences("gravador", MODE_PRIVATE)
        val numero = prefs.getInt("contador", 0) + 1
        val dataHora = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault()).format(Date())
        val nome = String.format(Locale.US, "gravacao_%03d_%s.wav", numero, dataHora)

        val valores = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, nome)
            put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, valores)
            ?: return null

        contentResolver.openOutputStream(uri)?.use { out ->
            out.write(cabecalhoWav(tamanho))
            FileInputStream(tmp).use { it.copyTo(out) }
        } ?: return null

        valores.clear()
        valores.put(MediaStore.Downloads.IS_PENDING, 0)
        contentResolver.update(uri, valores, null, null)

        prefs.edit().putInt("contador", numero).apply()
        return nome
    }

    private fun cabecalhoWav(tamanhoDados: Long): ByteArray {
        val byteRate = taxa * CANAIS * 2
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt((36 + tamanhoDados).toInt())
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(CANAIS.toShort())
            putInt(taxa)
            putInt(byteRate)
            putShort((CANAIS * 2).toShort())
            putShort(16)
            put("data".toByteArray())
            putInt(tamanhoDados.toInt())
        }.array()
    }

    private fun falhar(mensagem: String) {
        gravando = false
        projection?.stop()
        projection = null
        main.post {
            Toast.makeText(this, mensagem, Toast.LENGTH_LONG).show()
            ouvinte?.invoke(false, null)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }
}
