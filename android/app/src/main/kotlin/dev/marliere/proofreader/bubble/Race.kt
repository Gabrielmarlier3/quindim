package dev.marliere.proofreader.bubble

private const val KEYS_IN_PLACE = 2

// What the person means a field to have while a text the bubble wrote is on its way there: a key pressed right then may be written over or land out of place.
class Race(before: String, private val written: String, caret: Int) {
    // What the field last reported to have.
    var seen = before
        private set

    // The text written with all that the person typed since, and where the cursor belongs in it.
    var text = written
        private set
    var caret = caret
        private set

    // Whether what the bubble wrote is already there.
    var landed = false
        private set
    private var inPlace = 0

    // Whether the field now has something else than what the person means.
    val broken: Boolean get() = landed && seen != text

    // Whether the keys go where they should again.
    val over: Boolean get() = landed && !broken && inPlace >= KEYS_IN_PLACE

    // Follows a change as the field reported it; false when it does not add up, and then the field is to be taken as it is.
    fun follow(was: String, now: String): Boolean {
        shows(was)
        if (was != seen) return false
        seen = now
        if (!landed && now == written) {
            landed = true
            return true
        }
        if (!landed) {
            val typed = changeOf(written, now)
            if (typed.removed == typed.from && typed.added > typed.from && changeOf(was, now).from < typed.from) {
                landed = true
                type(0, now.substring(typed.from, typed.added))
                return true
            }
        }
        if (now.isEmpty()) {
            text = ""
            caret = 0
            return true
        }
        val change = changeOf(was, now)
        type(change.removed - change.from, now.substring(change.from, change.added))
        if (landed) inPlace = if (broken) 0 else inPlace + 1
        return true
    }

    // Tells that the field has what the bubble wrote, which native fields do not report.
    fun shows(now: String) {
        if (landed || now != written) return
        landed = true
        seen = written
    }

    private fun type(removed: Int, added: String) {
        val at = (caret - removed).coerceAtLeast(0)
        text = text.substring(0, at) + added + text.substring(caret)
        caret = at + added.length
    }
}
