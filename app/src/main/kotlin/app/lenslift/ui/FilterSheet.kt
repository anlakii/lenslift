package app.lenslift.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lenslift.core.Filter
import app.lenslift.core.Kind
import app.lenslift.core.Sort
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** The web portal's sidebar: type, sort, date range, days, tags, lenses and thumbnail size. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    val lib by vm.library.collectAsStateWithLifecycle()
    val f by vm.filter.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val tileSize by vm.tileSize.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<String?>(null) } // "from" or "to"
    var showAllDays by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Filters", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (!f.copy(query = "", view = app.lenslift.core.View.ALL).isDefault) {
                    TextButton(onClick = { vm.setFilter { Filter(query = it.query, view = it.view) } }) { Text("Clear all") }
                }
            }

            Section("Sort")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (s in Sort.entries) FilterChip(selected = sort == s, onClick = { vm.setSort(s) }, label = { Text(s.label) })
            }

            if ((lib.kindCounts[Kind.VIDEO] ?: 0) > 0 || f.kind != Kind.ALL) {
                Section("Type")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in Kind.entries) {
                        FilterChip(
                            selected = f.kind == k, onClick = { vm.setFilter { it.copy(kind = k) } },
                            label = { Text("${k.label}  ${lib.kindCounts[k] ?: 0}") },
                        )
                    }
                }
            }

            Section("Date range")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { picking = "from" }) { Text(if (f.from.isEmpty()) "From…" else fmtShortDay(f.from)) }
                Text("–")
                OutlinedButton(onClick = { picking = "to" }) { Text(if (f.to.isEmpty()) "To…" else fmtShortDay(f.to)) }
                if (f.from.isNotEmpty() || f.to.isNotEmpty()) TextButton(onClick = { vm.setFilter { it.copy(from = "", to = "") } }) { Text("Clear") }
            }

            Section("Days")
            if (lib.days.isEmpty()) Text("No photos yet", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val days = if (showAllDays) lib.days else lib.days.take(12)
                for (d in days) {
                    FilterChip(
                        selected = f.day == d.value,
                        onClick = { vm.setFilter { it.copy(day = if (it.day == d.value) null else d.value) } },
                        label = { Text("${fmtShortDay(d.value)}  ${d.count}") },
                    )
                }
            }
            if (lib.days.size > 12) {
                TextButton(onClick = { showAllDays = !showAllDays }) { Text(if (showAllDays) "Show fewer days" else "Show all ${lib.days.size} days") }
            }

            if (lib.tags.isNotEmpty()) {
                Section("Tags")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in lib.tags) {
                        FilterChip(
                            selected = f.tag == t.value,
                            onClick = { vm.setFilter { it.copy(tag = if (it.tag == t.value) null else t.value) } },
                            label = { Text("#${t.value}  ${t.count}") },
                        )
                    }
                }
            }

            if (lib.lenses.isNotEmpty() || f.lens != null) {
                Section("Lenses")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (l in lib.lenses) {
                        FilterChip(
                            selected = f.lens == l.value,
                            onClick = { vm.setFilter { it.copy(lens = if (it.lens == l.value) null else l.value) } },
                            label = { Text("${l.value}  ${l.count}") },
                        )
                    }
                }
                Text(
                    "Lenses come from shooting details: use “Read shooting details for all” to fill them in.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Section("Thumbnail size")
            Slider(
                value = tileSize.toFloat(), onValueChange = { vm.setTileSize(it.toInt()) },
                valueRange = 72f..220f, steps = 0, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    picking?.let { which ->
        val current = if (which == "from") f.from else f.to
        val state = rememberDatePickerState(
            initialSelectedDateMillis = current.takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() },
        )
        DatePickerDialog(
            onDismissRequest = { picking = null },
            confirmButton = {
                TextButton(onClick = {
                    val day = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() } ?: ""
                    vm.setFilter { if (which == "from") it.copy(from = day) else it.copy(to = day) }
                    picking = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = null }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
    )
}
