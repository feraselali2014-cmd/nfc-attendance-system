package com.nfcattendance.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nfcattendance.app.ui.theme.StatusColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val AMS: ZoneId = ZoneId.of("Europe/Amsterdam")
private val HHMM = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH).withZone(AMS)
private val DAY_TIME = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH).withZone(AMS)
private val DAY = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH).withZone(AMS)

internal fun hhmm(millis: Long): String = HHMM.format(Instant.ofEpochMilli(millis))
internal fun dayTime(millis: Long): String = DAY_TIME.format(Instant.ofEpochMilli(millis))
internal fun day(millis: Long): String = DAY.format(Instant.ofEpochMilli(millis))
internal fun dayTimeIso(iso: String?): String? = iso?.let { runCatching { DAY_TIME.format(Instant.parse(it)) }.getOrNull() }

@Composable
fun StatTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f))) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = color)
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun StatusChip(text: String, color: Color) {
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.14f)) {
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

@Composable
fun InfoRow(icon: ImageVector, label: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = color)
    }
}

fun sessionStatusColor(status: String): Color = when (status) {
    "OPEN" -> StatusColors.success
    "COMPLETED" -> StatusColors.checkout
    "INCOMPLETE" -> StatusColors.warning
    "CORRECTED" -> StatusColors.pending
    else -> StatusColors.neutral
}

fun sessionStatusLabel(status: String): String = com.nfcattendance.core.SessionStatus.parse(status).label

fun employeeStatusColor(status: String): Color = when (status) {
    "ACTIVE" -> StatusColors.success
    "TEMPORARILY_INACTIVE" -> StatusColors.warning
    else -> StatusColors.neutral
}

fun employeeStatusLabel(status: String): String = com.nfcattendance.core.EmployeeStatus.parse(status).label

val Gap = Arrangement.spacedBy(12.dp)
