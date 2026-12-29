package ar.conquista.app

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/** Casi en silencio: solo un aviso suave cuando te toca y otro si ganás. */
enum class Sfx(val res: Int, val vol: Float) {
    TURN(R.raw.turn, .22f), WIN(R.raw.win, .4f)
}

class Sound(ctx: Context) {
    private val pool = runCatching { SoundPool.Builder().setMaxStreams(4).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build() }.getOrNull()
    private val ids = Sfx.entries.associateWith { s -> runCatching { pool?.load(ctx, s.res, 1) }.getOrNull() ?: 0 }
    fun play(s: Sfx) { runCatching { pool?.play(ids[s] ?: 0, s.vol, s.vol, 1, 0, 1f) } }
    fun release() { pool?.release() }
}
