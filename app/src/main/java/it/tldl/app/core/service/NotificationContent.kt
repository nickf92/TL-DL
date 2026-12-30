package it.tldl.app.core.service

import android.content.Context
import android.content.res.Resources
import it.tldl.app.R

/** Whether the notification of a result shows the transcription, or only says that it is ready. */
object NotificationText {
    private const val KEY_SHOWN = "notification_shows_text"

    private fun prefs(context: Context) = context.getSharedPreferences("tldl_prefs", Context.MODE_PRIVATE)

    fun isShown(context: Context): Boolean = prefs(context).getBoolean(KEY_SHOWN, true)

    fun setShown(context: Context, shown: Boolean) = prefs(context).edit().putBoolean(KEY_SHOWN, shown).apply()
}

/** Title and text of the transcription notification. [expandable]: long text shown in full. */
internal data class NotificationContent(
    val title: String,
    val text: String,
    val expandable: Boolean = false,
)

/** The notification while [state] runs, or null when it is not a progress state. */
internal fun progressContent(resources: Resources, state: TranscriptionState): NotificationContent? = when (state) {
    TranscriptionState.Queued -> inProgress(resources, resources.getString(R.string.sheet_waiting))
    TranscriptionState.Decoding -> inProgress(resources, resources.getString(R.string.sheet_preparing))
    is TranscriptionState.Transcribing -> inProgress(resources, resources.getString(R.string.sheet_percent, state.progress))
    else -> null
}

private fun inProgress(resources: Resources, text: String) =
    NotificationContent(resources.getString(R.string.transcription_in_progress_title), text)

/**
 * The notification of a finished request: the app the audio came from as title (the app name
 * is already in the header), the transcription as text, unless [showText] is off. Null when there
 * is no result to show.
 */
internal fun resultContent(
    resources: Resources,
    state: TranscriptionState?,
    sourceApp: String?,
    showText: Boolean = true,
): NotificationContent? = when (state) {
    is TranscriptionState.Success -> NotificationContent(
        title = sourceApp?.let { resources.getString(R.string.voice_message_from, it) }
            ?: resources.getString(R.string.transcription_done_title),
        text = when {
            state.text.isBlank() -> resources.getString(R.string.sheet_no_speech_title)
            showText -> state.text
            else -> resources.getString(R.string.transcription_done_hidden_text)
        },
        expandable = showText,
    )
    is TranscriptionState.Error -> NotificationContent(
        resources.getString(R.string.sheet_failed_title), resources.getString(state.message)
    )
    else -> null
}

/** Names of the messaging apps that share voice messages most often. */
private val KNOWN_SOURCE_APPS = mapOf(
    "com.whatsapp" to "WhatsApp",
    "com.whatsapp.w4b" to "WhatsApp Business",
    "org.telegram.messenger" to "Telegram",
    "org.telegram.messenger.web" to "Telegram",
    "org.thunderdog.challegram" to "Telegram X",
    "org.thoughtcrime.securesms" to "Signal",
    "com.facebook.orca" to "Messenger",
    "com.instagram.android" to "Instagram",
    "com.google.android.apps.messaging" to "Messaggi",
    "com.discord" to "Discord",
    "com.viber.voip" to "Viber",
)

/** Packages that relay a share without being its source. */
private val NOT_A_SOURCE = setOf(
    "it.tldl.app",
    "android",
    "com.android.intentresolver",
    "com.android.systemui",
    "com.google.android.intentresolver",
)

/**
 * The name of the app that shared the audio, from its [packageName]; [lookUpLabel] asks the
 * system for apps not in the list. Null when unknown.
 */
internal fun sourceAppLabel(packageName: String?, lookUpLabel: (String) -> String? = { null }): String? {
    if (packageName.isNullOrBlank()) return null
    val name = packageName.removeSuffix(".debug").removeSuffix(".bench")
    if (name in NOT_A_SOURCE) return null
    return KNOWN_SOURCE_APPS[packageName] ?: lookUpLabel(packageName)?.takeIf { it.isNotBlank() }
}
