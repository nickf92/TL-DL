package it.tldl.app.core.stt

interface TextCleanerEngine {
    fun cleanText(rawText: String): String
}

/** Whether the cleaner works on voice messages in [language]: its rules are tuned for Italian. */
fun canCleanText(language: String): Boolean = language == "it"

typealias LocalTextCleaner = TextCleaner
typealias RuleBasedTextCleaner = TextCleaner
