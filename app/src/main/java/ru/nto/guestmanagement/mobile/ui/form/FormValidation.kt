package ru.nto.guestmanagement.mobile.ui.form

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import ru.nto.guestmanagement.mobile.R
import ru.nto.guestmanagement.mobile.data.CreateRequestBody
import ru.nto.guestmanagement.mobile.data.toApi

internal data class FormValues(
    val fullName: String = "",
    val phone: String = "",
    val organization: String = "",
    val purpose: String = "",
    val date: String = "",
    val validFrom: String = "",
    val validTo: String = "",
)

internal data class FormValidation(val errors: Map<String, Int>, val body: CreateRequestBody?)

private val dateFormat = DateTimeFormatter.ofPattern("dd.MM.uuuu", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)

internal fun validateForm(values: FormValues, now: LocalDateTime): FormValidation {
    val errors = linkedMapOf<String, Int>()
    val name = values.fullName.trim()
    val phone = values.phone.trim()
    val organization = values.organization.trim()
    val purpose = values.purpose.trim()
    if (name.length !in 5..150) errors["fullName"] = R.string.form_error_full_name
    if (!phone.matches(Regex("\\+7[0-9]{10}"))) errors["phone"] = R.string.form_error_phone
    if (organization.length > 150) errors["organization"] = R.string.form_error_organization
    if (purpose.length !in 5..200) errors["purpose"] = R.string.form_error_purpose

    val date = parseDate(values.date.trim())
    val from = parseTime(values.validFrom.trim())
    val to = parseTime(values.validTo.trim())
    if (date == null) errors["date"] = R.string.form_error_date
    if (from == null) errors["validFrom"] = R.string.form_error_time_from_format
    if (to == null) errors["validTo"] = R.string.form_error_time_to_format
    val start = if (date != null && from != null) date.atTime(from) else null
    val end = if (date != null && to != null) date.atTime(to) else null
    if (start != null && start.isBefore(now)) errors["validFrom"] = R.string.form_error_time_from_past
    if (from != null && to != null && !to.isAfter(from)) errors["validTo"] = R.string.form_error_time_to_order

    return FormValidation(errors, if (errors.isEmpty() && start != null && end != null) {
        CreateRequestBody(name, phone, organization.ifEmpty { null }, purpose, start.toApi(), end.toApi())
    } else null)
}

private fun parseDate(value: String): LocalDate? {
    if (!value.matches(Regex("[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}"))) return null
    return try { LocalDate.parse(value, dateFormat) } catch (_: java.time.DateTimeException) { null }
}

private fun parseTime(value: String): LocalTime? {
    if (!value.matches(Regex("[0-9]{2}:[0-9]{2}"))) return null
    return try { LocalTime.parse(value, timeFormat) } catch (_: java.time.DateTimeException) { null }
}
