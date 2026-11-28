package com.exemplo.gravadorloopback

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast

/** Sem interface: pede as permissões, inicia o botão flutuante e fecha. */
class MainActivity : Activity() {

    private val REQ_OVERLAY = 1
    private val REQ_PERMISSOES = 2

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        verificarOverlay()
    }

    private fun verificarOverlay() {
        if (Settings.canDrawOverlays(this)) {
            verificarPermissoes()
        } else {
            Toast.makeText(
                this, "Ative \"Exibir sobre outros apps\" para o Gravador Loopback",
                Toast.LENGTH_LONG
            ).show()
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                REQ_OVERLAY
            )
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_OVERLAY) {
            if (Settings.canDrawOverlays(this)) {
                verificarPermissoes()
            } else {
                Toast.makeText(this, "Permissão de sobreposição necessária", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun verificarPermissoes() {
        val faltando = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            faltando.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            faltando.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (faltando.isNotEmpty()) {
            requestPermissions(faltando.toTypedArray(), REQ_PERMISSOES)
        } else {
            iniciarBotao()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSOES) iniciarBotao()
    }

    private fun iniciarBotao() {
        startForegroundService(Intent(this, OverlayService::class.java))
        finish()
    }
}
