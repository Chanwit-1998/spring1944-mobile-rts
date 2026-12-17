package com.s44.mobilerts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.media.ToneGenerator
import java.util.Locale

class SoundManager(context: Context) {
    private val soundPool: SoundPool
    private val rifleIds = mutableListOf<Int>()
    private val cannonIds = mutableListOf<Int>()
    private val boomIds = mutableListOf<Int>()
    private val toneFallback = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 20) }.getOrNull()
    private var lastPlayMs = 0L

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder()
            .setMaxStreams(10)
            .setAudioAttributes(attrs)
            .build()
        reload(context)
    }

    fun reload(context: Context) {
        rifleIds.clear()
        cannonIds.clear()
        boomIds.clear()

        // 1. Load bundled real Spring: 1944 WAV audio from assets/s44/sounds/
        val assetList = runCatching { context.assets.list("s44/sounds") }.getOrNull() ?: emptyArray()
        for (fn in assetList) {
            val lower = fn.lowercase(Locale.US)
            val id = runCatching {
                context.assets.openFd("s44/sounds/$fn").use { afd ->
                    soundPool.load(afd, 1)
                }
            }.getOrNull() ?: continue
            categorize(lower, id)
        }

        // 2. Also load any extra sounds imported by the user from .zip/.sdz
        for (f in S44Importer.listSoundFiles(context)) {
            val id = runCatching { soundPool.load(f.absolutePath, 1) }.getOrNull() ?: continue
            categorize(f.name.lowercase(Locale.US), id)
        }
    }

    private fun categorize(lower: String, id: Int) {
        when {
            lower.contains("explo") || lower.contains("boom") -> boomIds.add(id)
            lower.contains("cannon") || lower.contains("105mm") || lower.contains("37mm") || lower.contains("piat") -> cannonIds.add(id)
            else -> rifleIds.add(id)
        }
    }

    fun playShot(heavy: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastPlayMs < 70) return
        lastPlayMs = now

        val pool = if (heavy && cannonIds.isNotEmpty()) cannonIds else rifleIds
        if (pool.isNotEmpty()) {
            val vol = if (heavy) 0.42f else 0.25f
            soundPool.play(pool.random(), vol, vol, 1, 0, if (heavy) 0.96f else 1.02f)
        } else {
            toneFallback?.startTone(if (heavy) ToneGenerator.TONE_DTMF_1 else ToneGenerator.TONE_PROP_BEEP, 20)
        }
    }

    fun playExplosion() {
        if (boomIds.isNotEmpty()) {
            soundPool.play(boomIds.random(), 0.55f, 0.55f, 2, 0, 0.90f)
        }
    }

    fun release() {
        soundPool.release()
        toneFallback?.release()
    }
}
