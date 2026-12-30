package it.tldl.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The app takes its texts from res/values/strings.xml: none written in the code of the screens,
 * the notifications or the share menu. Names and descriptions of the models are in the catalog.
 */
class NoHardcodedUiTextTest {

    private val sources = listOf(
        "MainActivity.kt",
        "TransparentShareActivity.kt",
        "ui/TranscriptionBottomSheet.kt",
        "ui/HistoryHome.kt",
        "ui/SettingsParts.kt",
        "ui/About.kt",
        "ui/Wordmark.kt",
        "ui/ShareBatch.kt",
        "core/service/NotificationContent.kt",
        "core/service/TranscriptionService.kt",
        "ShareShortcuts.kt",
    ).map { File("src/main/java/it/tldl/app/$it") }

    /** A string that starts like a sentence, e.g. "Copia" or "Vocale da $app". */
    private val literalText = Regex(""""\p{Lu}\p{Ll}""")
    /** Not shown to the user: comments, log lines and the names of the messaging apps. */
    private val notShown = Regex("""^\s*(\*|//|/\*)|\bLog\.|^\s*"[a-z.0-9]+" to "|@Deprecated""")

    @Test
    fun `screens have no text written in the code`() {
        val found = sources.flatMap { file ->
            assertTrue("Missing ${file.path}", file.exists())
            // The previews at the end of a file may use sample data.
            file.readLines().takeWhile { !it.trimStart().startsWith("@Preview") && "PREVIEW_" !in it }.mapIndexedNotNull { index, line ->
                if (literalText.containsMatchIn(line) && !notShown.containsMatchIn(line)) "${file.name}:${index + 1}: ${line.trim()}" else null
            }
        }
        assertTrue("Texts to move to strings.xml:\n" + found.joinToString("\n"), found.isEmpty())
    }
}
