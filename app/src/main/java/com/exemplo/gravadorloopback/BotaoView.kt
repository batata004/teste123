package com.exemplo.gravadorloopback

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** Botão redondo desenhado à mão: REC (parado), quadrado grande (gravando) e X (cancelar). */
class BotaoView(contexto: Context) : View(contexto) {

    enum class Estado { PARADO, GRAVANDO, CANCELANDO }

    var estado: Estado = Estado.PARADO
        set(valor) {
            if (field != valor) {
                field = valor
                invalidate()
            }
        }

    private val fundo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borda = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val preenchimento = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val traco = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }
    private val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val retangulo = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val cx = w / 2f
        val cy = height / 2f

        borda.strokeWidth = w * 0.045f
        val raio = w / 2f - borda.strokeWidth / 2f

        fundo.color = when (estado) {
            Estado.PARADO -> Color.parseColor("#E6444444")
            Estado.GRAVANDO -> Color.parseColor("#E6D32F2F")
            Estado.CANCELANDO -> Color.parseColor("#E6F57C00")
        }
        canvas.drawCircle(cx, cy, raio, fundo)
        canvas.drawCircle(cx, cy, raio, borda)

        when (estado) {
            Estado.PARADO -> {
                texto.textSize = w * 0.30f
                val y = cy - (texto.descent() + texto.ascent()) / 2f
                canvas.drawText("REC", cx, y, texto)
            }
            Estado.GRAVANDO -> {
                // Quadrado de STOP grande (46% do diâmetro do botão)
                val lado = w * 0.46f
                retangulo.set(cx - lado / 2f, cy - lado / 2f, cx + lado / 2f, cy + lado / 2f)
                canvas.drawRoundRect(retangulo, lado * 0.12f, lado * 0.12f, preenchimento)
            }
            Estado.CANCELANDO -> {
                val d = w * 0.22f
                traco.strokeWidth = w * 0.10f
                canvas.drawLine(cx - d, cy - d, cx + d, cy + d, traco)
                canvas.drawLine(cx - d, cy + d, cx + d, cy - d, traco)
            }
        }
    }
}
