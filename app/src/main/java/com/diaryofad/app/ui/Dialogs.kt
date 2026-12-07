package com.diaryofad.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun startOfTodayUtcMillis(): Long =
    LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** Two steps: pick a date, then a time. Only future moments are accepted. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDialog(
    existing: Long?,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
    onClear: (() -> Unit)?,
) {
    var date by remember { mutableStateOf<LocalDate?>(null) }
    val zone = ZoneId.systemDefault()
    val initial = existing?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
        ?: LocalDateTime.now().plusHours(1).withMinute(0)

    if (date == null) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initial.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= startOfTodayUtcMillis()
            },
        )
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(
                    enabled = state.selectedDateMillis != null,
                    onClick = {
                        state.selectedDateMillis?.let {
                            date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        }
                    },
                ) { Text("Next") }
            },
            dismissButton = {
                Row {
                    if (onClear != null) TextButton(onClick = onClear) { Text("Remove reminder") }
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            },
        ) { DatePicker(state = state, title = { Text("Remind me on", Modifier.padding(start = 24.dp, top = 16.dp)) }) }
    } else {
        val time = rememberTimePickerState(initial.hour, initial.minute, is24Hour = false)
        val picked = LocalDateTime.of(date, LocalTime.of(time.hour, time.minute))
        val valid = picked.atZone(zone).toInstant().isAfter(Instant.now())
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Remind me at") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TimePicker(state = time)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Icon(Icons.Default.CalendarMonth, null, tint = MaterialTheme.colorScheme.secondary)
                        Text(
                            "  " + picked.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (valid) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                        )
                    }
                    if (!valid) Text("Pick a time in the future", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = { onConfirm(picked.atZone(zone).toInstant().toEpochMilli()) }) { Text("Set reminder") }
            },
            dismissButton = { TextButton(onClick = { date = null }) { Text("Back") } },
        )
    }
}

fun formatTime(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a"))

fun formatDay(ms: Long): String {
    val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    val pattern = if (d.year == LocalDate.now().year) "d MMM" else "d MMM yyyy"
    return d.format(DateTimeFormatter.ofPattern(pattern))
}

fun formatReminder(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
