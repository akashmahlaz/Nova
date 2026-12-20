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

/** Formatting in the device's locale and time zone, with dynamic ISO-4217 currencies. */
object Fmt {
    private fun locale(): Locale = Locale.getDefault()
    private fun timeFmt() = DateTimeFormatter.ofPattern("h:mm a", locale())
    private fun dayTimeFmt() = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", locale())
    private fun dayFmt() = DateTimeFormatter.ofPattern("EEE d MMM", locale())

    /** ISO-4217 currency code for the device locale (used only before server currency arrives). */
    fun localCurrencyCode(): String =
        runCatching { NumberFormat.getCurrencyInstance(locale()).currency?.currencyCode }.getOrNull() ?: "USD"

    fun money(cents: Long, currency: String = ""): String {
        val code = currency.trim().uppercase().ifBlank { localCurrencyCode() }
        val cur = runCatching { Currency.getInstance(code) }.getOrNull()
            ?: return "$code ${"%.2f".format(cents / 100.0)}"
        val digits = cur.defaultFractionDigits.coerceAtLeast(0)
        var divisor = 1L
        repeat(digits) { divisor *= 10L }
        val showFraction = digits > 0 && (cents % divisor != 0L)
        val f = NumberFormat.getCurrencyInstance(locale()).apply {
            this.currency = cur
            maximumFractionDigits = if (showFraction) digits else 0
            minimumFractionDigits = maximumFractionDigits
        }
        return f.format(cents.toDouble() / divisor.toDouble())
    }

    fun instant(iso: String?): Instant? = iso?.let { runCatching { Instant.parse(it) }.getOrNull() }
    private fun zoned(iso: String?): ZonedDateTime? = instant(iso)?.atZone(ZoneId.systemDefault())

    fun time(iso: String?): String = zoned(iso)?.format(timeFmt())?.uppercase(locale()) ?: ""
    fun day(iso: String?): String = zoned(iso)?.format(dayFmt()) ?: ""

    fun dayTime(iso: String?): String {
        val z = zoned(iso) ?: return ""
        return if (z.toLocalDate() == LocalDate.now()) "Today ${z.format(timeFmt())}" else z.format(dayTimeFmt())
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

    /** Displays an international E.164 phone number without assuming any single country. */
    fun phone(e164: String?): String = e164?.trim().orEmpty()

    /** Landline detection cannot be assumed globally from a single country prefix. */
    fun isLandline(@Suppress("UNUSED_PARAMETER") e164: String?): Boolean = false

    /** Cleans a phone number for searching and dialing; server validates E.164 with libphonenumber. */
    fun toE164(input: String): String = input.filter { it.isDigit() || it == '+' }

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

    fun shortId(id: String): String = "NV-" + id.filter { it.isLetterOrDigit() }.take(6).uppercase(Locale.ROOT)
}
