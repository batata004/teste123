package com.exemplo.gravadorloopback

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast

/** Transparente: só pede a autorização de captura de áudio e inicia a gravação. */
class CapturaActivity : Activity() {

    private val REQ_PERMISSAO = 1
    private val REQ_CAPTURA = 2

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            pedirCaptura()
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_PERMISSAO)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSAO) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                pedirCaptura()
            } else {
                Toast.makeText(this, "Permissão de áudio negada", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun pedirCaptura() {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURA)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CAPTURA) {
            if (resultCode == RESULT_OK && data != null) {
                startForegroundService(
                    Intent(this, RecorderService::class.java)
                        .setAction(RecorderService.ACTION_START)
                        .putExtra(RecorderService.EXTRA_CODE, resultCode)
                        .putExtra(RecorderService.EXTRA_DATA, data)
                )
            } else {
                Toast.makeText(this, "Captura não autorizada", Toast.LENGTH_LONG).show()
            }
            finish()
        }
    }
}
