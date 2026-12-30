package it.tldl.app.core.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.core.content.ContextCompat

/**
 * Asks the other apps to be quiet while a voice message plays, and calls [onInterrupted] when it
 * must stop: a call or another player starts, or the headphones are unplugged.
 */
class PlaybackInterruptions(private val context: Context, private val onInterrupted: () -> Unit) {

    companion object {
        /** For the player too: the phone treats the audio as speech. */
        val AUDIO_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var isActive = false

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AUDIO_ATTRIBUTES)
        .setOnAudioFocusChangeListener(::onFocusChange)
        .build()

    internal fun onFocusChange(change: Int) {
        // Not for a short sound that only asks to lower the volume, such as a notification.
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) onInterrupted()
    }

    /** Unplugged headphones: the voice would go on from the loudspeaker. */
    private val headphonesReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onInterrupted()
    }

    /** To call before playing. False when the phone does not allow it now, e.g. during a call. */
    fun start(): Boolean {
        if (isActive) return true
        if (audioManager.requestAudioFocus(focusRequest) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        ContextCompat.registerReceiver(
            context, headphonesReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isActive = true
        return true
    }

    /** To call when the voice message is paused or over: the other apps can go on. */
    fun stop() {
        if (!isActive) return
        isActive = false
        context.unregisterReceiver(headphonesReceiver)
        audioManager.abandonAudioFocusRequest(focusRequest)
    }
}
