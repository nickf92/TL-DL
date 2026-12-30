package it.tldl.app.ui

import android.content.res.Resources
import it.tldl.app.R
import it.tldl.app.core.service.TranscriptionState

/** One of several voice messages shared at once: which one is shown, and the way to the others. */
data class SheetBatch(
    /** "Vocale 2 di 5". */
    val label: String,
    /** Where the whole batch is, such as "2 completati · 3 in coda". */
    val summary: String?,
    /** Shows the previous or next voice message; null at either end. */
    val onPreviousClick: (() -> Unit)?,
    val onNextClick: (() -> Unit)?,
    /** Stops every unfinished voice message. */
    val onCancelAllClick: () -> Unit,
)

/** "Vocale 2 di 5" for one of several shared voice notes; null for a single one. */
internal fun batchLabel(resources: Resources, index: Int, total: Int): String? =
    if (total <= 1 || index !in 0 until total) null
    else resources.getString(R.string.batch_position, index + 1, total)

/**
 * One line on the whole batch, such as "2 completati · 1 in corso · 2 in coda";
 * null for a single voice note. Failed and cancelled notes count as done.
 */
internal fun batchSummary(resources: Resources, states: List<TranscriptionState>): String? {
    if (states.size <= 1) return null
    val done = states.count { it.isTerminal }
    val queued = states.count { it is TranscriptionState.Queued || it is TranscriptionState.Idle }
    val running = states.size - done - queued
    return buildList {
        if (done > 0) add(resources.getQuantityString(R.plurals.batch_done, done, done))
        if (running > 0) add(resources.getString(R.string.batch_running, running))
        if (queued > 0) add(resources.getString(R.string.batch_queued, queued))
    }.joinToString(" · ")
}

/** The notes "Annulla tutti" stops: those not yet finished, in order. */
internal fun <T> unfinished(ids: List<T>, stateOf: (T) -> TranscriptionState): List<T> =
    ids.filterNot { stateOf(it).isTerminal }
