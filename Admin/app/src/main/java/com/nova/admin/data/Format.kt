package com.nova.admin.data

import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale

/** Formatting in New Zealand style, in the phone's time zone. */
object Fmt {
    private val nz = Locale.forLanguageTag("en-NZ")
    private val time = DateTimeFormatter.ofPattern("h:mm a", nz)
    private val dayTime = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", nz)
    private val day = DateTimeFormatter.ofPattern("EEE d MMM", nz)

    fun money(cents: Long, currency: String = "NZD"): String {
        val f = NumberFormat.getCurrencyInstance(nz)
        runCatching { f.currency = Currency.getInstance(currency) }
        f.maximumFractionDigits = if (cents % 100 == 0L) 0 else 2
        f.minimumFractionDigits = f.maximumFractionDigits
        return f.format(cents / 100.0).replace("NZ$", "$")
    }

    fun instant(iso: String?): Instant? = iso?.let { runCatching { Instant.parse(it) }.getOrNull() }
    private fun zoned(iso: String?): ZonedDateTime? = instant(iso)?.atZone(ZoneId.systemDefault())

    fun time(iso: String?): String = zoned(iso)?.format(time)?.lowercase(nz)?.replace(" ", " ")?.uppercase(nz) ?: ""
    fun day(iso: String?): String = zoned(iso)?.format(day) ?: ""

    fun dayTime(iso: String?): String {
        val z = zoned(iso) ?: return ""
        return if (z.toLocalDate() == LocalDate.now()) "Today ${z.format(time)}" else z.format(dayTime)
    }

    fun ago(iso: String?): String {
        val i = instant(iso) ?: return ""
        val s = Duration.between(i, Instant.now()).seconds
        return when {
            s < 60 -> "just now"
            s < 3600 -> "${s / 60} min ago"
            s < 86_400 -> "${s / 3600} h ago"
            else -> day(iso)
        }
    }

    fun minutesSince(iso: String?): Long = instant(iso)?.let { Duration.between(it, Instant.now()).toMinutes() } ?: 0

    fun clock(seconds: Long): String = "%d:%02d".format(seconds / 60, seconds % 60)

    fun km(meters: Long): String = if (meters < 1000) "$meters m" else "%.1f km".format(meters / 1000.0)
    fun mins(seconds: Long): String = "${(seconds + 59) / 60} min"

    /** "+64215550142" -> "021 555 0142", landlines "+6443801000" -> "04 380 1000". */
    fun phone(e164: String?): String {
        if (e164.isNullOrBlank()) return ""
        if (!e164.startsWith("+64")) return e164
        val n = "0" + e164.removePrefix("+64")
        return when {
            n.startsWith("02") && n.length >= 9 -> "${n.take(3)} ${n.drop(3).take(3)} ${n.drop(6)}"
            n.length == 9 -> "${n.take(2)} ${n.drop(2).take(3)} ${n.drop(5)}"
            else -> n
        }
    }

    fun isLandline(e164: String?): Boolean = e164 != null && e164.startsWith("+64") && !e164.startsWith("+642")

    /** Best-effort NZ number to E.164, for searching and dialing. Server does the real check. */
    fun toE164(input: String): String {
        val d = input.filter { it.isDigit() || it == '+' }
        return when {
            d.startsWith("+") -> d
            d.startsWith("64") -> "+$d"
            d.startsWith("0") -> "+64" + d.drop(1)
            else -> d
        }
    }

    fun initials(name: String): String =
        name.split(' ', '-').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }

    fun firstName(name: String): String = name.trim().substringBefore(' ').ifEmpty { name }

    fun status(s: String): String = when (s) {
        "requested" -> "Finding driver"
        "accepted" -> "On the way"
        "arriving" -> "Driver outside"
        "in_progress" -> "In car"
        "completed" -> "Done"
        "cancelled" -> "Cancelled"
        "expired", "no_drivers" -> "No driver"
        "scheduled" -> "Later"
        else -> s.replace('_', ' ')
    }

    fun shortId(id: String): String = "NV-" + id.filter { it.isLetterOrDigit() }.take(6).uppercase(nz)
}
