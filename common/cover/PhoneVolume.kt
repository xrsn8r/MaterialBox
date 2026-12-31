package app.materialbox.common

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The phone's own media volume, so the buttons on its side move this too. Keep one for the whole app. */
internal class PhoneVolume(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    /** It can't be changed on some devices. */
    val fixed = audio.isVolumeFixed
    private val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    private fun real() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    private val now = MutableStateFlow(real().toFloat() / max)
    val level: StateFlow<Float> = now

    init {
        val receiver = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) = look() }
        ContextCompat.registerReceiver(context, receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** The phone only has so many steps. Between two of them the line stays where the finger left it. */
    private fun look() { if ((now.value * max).roundToInt() != real()) now.value = real().toFloat() / max }

    fun set(to: Float) {
        now.value = to; val step = (to * max).roundToInt()
        if (step != real()) runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) }
    }
}
