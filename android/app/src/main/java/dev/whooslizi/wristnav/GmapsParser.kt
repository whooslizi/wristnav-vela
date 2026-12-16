package dev.whooslizi.wristnav

/**
 * Reads a Google Maps navigation notification's text fields.
 * shortcut: the wording is EN/VI guesses from public parsers, not captured samples; update the
 * patterns once "Log navigation notifications" has recorded real ones (see docs/research.md §3).
 */
object GmapsParser {
    private val RI = RegexOption.IGNORE_CASE

    private val DIST = Regex("""(\d+(?:[.,]\d+)?)\s?(km|mi|m|ft|yd)\b""", RI)
    private val HOURS = Regex("""(\d+)\s?(?:hours?|hrs?|h|giờ)""", RI)
    private val MINUTES = Regex("""(\d+)\s?(?:minutes?|mins?|phút)""", RI)
    private val CLOCK = Regex("""(\d{1,2}):(\d{2})\s?(am|pm|sa|ch)?""", RI)
    private val EXIT = Regex("""(\d+)(?:st|nd|rd|th)\s+exit|lối ra thứ\s*(\d+)""", RI)
    private val STREET_MARKER = Regex("""\b(?:onto|toward|towards|on)\s+|\s(?:vào|về phía|lên|theo)\s+""", RI)

    // Checked in order: the most specific phrases first.
    private val ARROWS: List<Pair<Regex, String>> = buildList {
        add(Regex("""u-turn|quay đầu""", RI) to "uturn_left")
        add(Regex("""roundabout|bùng binh|vòng xuyến""", RI) to "roundabout")
        add(Regex("""\bmerge\b|nhập vào|nhập làn""", RI) to "merge")
        add(Regex("""arrive|destination|đến nơi|điểm đến""", RI) to "arrive")
        for ((en, vi) in listOf("left" to "trái", "right" to "phải")) {
            add(Regex("""sharp $en|rẽ gắt (?:sang )?$vi""", RI) to "sharp_$en")
            add(Regex("""slight $en|bear $en|chếch (?:sang )?$vi""", RI) to "slight_$en")
            add(Regex("""keep $en|giữ (?:bên )?$vi|đi (?:về )?bên $vi""", RI) to "fork_$en")
            add(Regex("""(?:ramp|exit)\b.*\b$en\b|$en\b.*\b(?:ramp|exit)\b|(?:lối ra|đường nhánh).*$vi""", RI) to "ramp_$en")
            add(Regex("""\b$en\b|rẽ $vi|sang $vi""", RI) to en)
        }
        add(Regex("""continue|straight|\bhead\b|đi thẳng|tiếp tục""", RI) to "straight")
    }

    fun parse(title: String, text: String, subText: String, bigText: String): NavState? {
        val instruction = listOf(title, text, bigText).joinToString(" ")
        val arrow = ARROWS.firstOrNull { it.first.containsMatchIn(instruction) }?.second
        val dist = meters(title) ?: meters(text)
        val street = street(text) ?: street(title)
        if (arrow == null && dist == null) return null // text alone could be any ongoing Maps notification
        return NavState(
            src = Source.GMAPS,
            arrow = arrow ?: "unknown",
            dist = dist,
            exit = EXIT.find(instruction)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toInt(),
            street = street,
            eta = clock(subText),
            remainDist = meters(subText),
            remainTime = seconds(subText),
        )
    }

    /** First distance in [s], in metres. */
    fun meters(s: String): Int? {
        val m = DIST.find(s) ?: return null
        val v = m.groupValues[1].replace(',', '.').toDouble()
        val factor = when (m.groupValues[2].lowercase()) {
            "km" -> 1000.0
            "mi" -> 1609.344
            "ft" -> 0.3048
            "yd" -> 0.9144
            else -> 1.0
        }
        return Math.round(v * factor).toInt()
    }

    fun seconds(s: String): Int? {
        val h = HOURS.find(s)?.groupValues?.get(1)?.toInt()
        val min = MINUTES.find(s)?.groupValues?.get(1)?.toInt()
        if (h == null && min == null) return null
        return ((h ?: 0) * 60 + (min ?: 0)) * 60
    }

    /** A clock time in [s] as 24-hour "HH:MM". */
    fun clock(s: String): String? {
        val m = CLOCK.find(s) ?: return null
        var h = m.groupValues[1].toInt()
        val suffix = m.groupValues[3].lowercase()
        if ((suffix == "pm" || suffix == "ch") && h < 12) h += 12
        if ((suffix == "am" || suffix == "sa") && h == 12) h = 0
        return "%02d:%s".format(h, m.groupValues[2])
    }

    private fun street(s: String): String? {
        val t = s.trim()
        if (t.isEmpty()) return null
        STREET_MARKER.find(t)?.let { return t.substring(it.range.last + 1).trim().ifEmpty { null } }
        val isInstruction = DIST.containsMatchIn(t) || ARROWS.any { it.first.containsMatchIn(t) }
        return if (isInstruction) null else t
    }
}
