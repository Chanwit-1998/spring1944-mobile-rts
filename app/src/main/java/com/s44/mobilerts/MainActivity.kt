package com.s44.mobilerts

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var soundManager: SoundManager
    private lateinit var engine: GameEngine
    private lateinit var gameView: GameView
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val pickArchiveRequest = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()

        soundManager = SoundManager(this)
        val initialUnits = S44Importer.loadUnitDefs(this)
        engine = GameEngine(initialUnits, soundManager)
        val hasImported = java.io.File(S44Importer.getImportDir(this), "units.json").exists()
        engine.dataSourceLabel = if (hasImported) "S44 Imported (${initialUnits.size})" else "S44 GitHub (${initialUnits.size})"

        gameView = GameView(this, engine) {
            openArchivePicker()
        }
        setContentView(gameView)
    }

    private fun openArchivePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, pickArchiveRequest)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == pickArchiveRequest && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            Toast.makeText(this, "Importing Spring: 1944 archive...", Toast.LENGTH_SHORT).show()
            ioExecutor.execute {
                val res = runCatching { S44Importer.importArchive(this, uri) }
                    .getOrElse { ImportResult(0, 0, 0, "Import failed: ${it.message}") }
                val units = S44Importer.loadUnitDefs(this)
                runOnUiThread {
                    soundManager.reload(this)
                    gameView.clearIconCache()
                    if (res.unitCount > 0) {
                        synchronized(engine) { engine.updateCatalog(units, "S44 Imported (${res.unitCount})") }
                    }
                    Toast.makeText(this, res.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun hideSystemBars() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdownNow()
        soundManager.release()
    }
}
