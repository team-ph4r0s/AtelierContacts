package team.pharos.common

import java.util.Locale

data class ContactHealth(val score: Int, val issues: List<String>)

object ContactHealthAnalyzer {
    private const val PENALTY_PER_ISSUE = 20

    fun analyze(contact: ContactRecord): ContactHealth {
        val issues = buildList {
            if (needsNameCleanup(contact.displayName)) {
                add("Display name needs cleanup")
            }
            if (contact.effectivePhones().any { PhoneNormalizer.normalize(it.number) == null }) {
                add("Phone number is not normalized")
            }
            if (contact.birthday.isNullOrBlank()) {
                add("Birthday is missing")
            }
            if (contact.note.isBlank() && contact.tags.isEmpty()) {
                add("Note and tags are missing")
            }
        }
        return ContactHealth(
            score = (100 - issues.size * PENALTY_PER_ISSUE).coerceAtLeast(0),
            issues = issues
        )
    }

    private fun needsNameCleanup(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return true
        return name != trimmed ||
            trimmed == trimmed.lowercase(Locale.ROOT) ||
            trimmed == trimmed.uppercase(Locale.ROOT)
    }
}
