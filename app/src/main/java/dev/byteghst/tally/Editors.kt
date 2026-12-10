@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.LocalDateTime

private fun fs(d: Double?): String = d?.let { num(it) } ?: ""
private fun fi(i: Int?): String = i?.toString() ?: ""

// ---------------------------------------------------------------------------
// Exam editor
// ---------------------------------------------------------------------------

@Composable
fun ExamEditScreen(id: String?) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val existing = remember(id) { Store.exams.firstOrNull { it.id == id } }

    var name by remember { mutableStateOf(existing?.name ?: "") }
    var type by remember { mutableStateOf(existing?.type ?: Store.defaultType) }
    var date by remember { mutableStateOf(existing?.date ?: LocalDate.now().toString()) }
    var start by remember { mutableStateOf(existing?.startTime) }
    var end by remember { mutableStateOf(existing?.endTime) }
    var status by remember { mutableStateOf(existing?.status ?: "upcoming") }
    var configId by remember { mutableStateOf(existing?.configId) }
    var mcqCount by remember { mutableStateOf(fi(existing?.mcqCount?.takeIf { it > 0 })) }
    var mcqMarks by remember { mutableStateOf(fs(existing?.mcqMarks?.takeIf { it > 0 })) }
    var wCount by remember { mutableStateOf(fi(existing?.writtenCount?.takeIf { it > 0 })) }
    var wMarks by remember { mutableStateOf(fs(existing?.writtenMarks?.takeIf { it > 0 })) }
    var negative by remember { mutableStateOf(fs(existing?.negative?.takeIf { it > 0 })) }
    var correct by remember { mutableStateOf(fi(existing?.mcqCorrect)) }
    var wrong by remember { mutableStateOf(fi(existing?.mcqWrong)) }
    var unanswered by remember { mutableStateOf(fi(existing?.mcqUnanswered)) }
    var written by remember { mutableStateOf(fs(existing?.writtenObtained)) }
    var manual by remember { mutableStateOf(fs(existing?.manualScore)) }
    var rank by remember { mutableStateOf(fi(existing?.rank)) }
    var participants by remember { mutableStateOf(fi(existing?.participants)) }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    fun applyConfig(cid: String?, t: String) {
        val c = Store.configs.firstOrNull { it.id == cid } ?: return
        val ct = c.forType(t)
        negative = fs(c.negative.takeIf { it > 0 })
        if (ct != null) {
            mcqCount = fi(ct.mcqCount.takeIf { it > 0 })
            mcqMarks = fs(ct.mcqMarks.takeIf { it > 0 })
            wCount = fi(ct.writtenCount.takeIf { it > 0 })
            wMarks = fs(ct.writtenMarks.takeIf { it > 0 })
        }
    }

    val preview = score(
        mcqCount.toIntOrNull() ?: 0, parseNum(mcqMarks) ?: 0.0,
        wCount.toIntOrNull() ?: 0, parseNum(wMarks) ?: 0.0,
        parseNum(negative) ?: 0.0,
        correct.toIntOrNull(), wrong.toIntOrNull(), parseNum(written), parseNum(manual)
    )
    val hasResult = correct.isNotBlank() || wrong.isNotBlank() || written.isNotBlank() || manual.isNotBlank()

    ScreenFrame(title = if (existing == null) "New exam" else "Edit exam", onBack = { nav.pop() }) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            TField(name, { name = it }, "Exam name")
            ConnectedGroup(
                listOf("Daily", "Weekly", "Monthly"), EXAM_TYPES.indexOf(type).coerceAtLeast(0),
                { type = EXAM_TYPES[it]; applyConfig(configId, type) }
            )
            if (Store.configs.isNotEmpty()) {
                SectionLabel("Scoring template")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    FilterChip(selected = configId == null, onClick = { configId = null }, label = { Text("None") })
                    Store.configs.forEach { c ->
                        FilterChip(
                            selected = configId == c.id,
                            onClick = { configId = c.id; applyConfig(c.id, type) },
                            label = { Text(c.name) }
                        )
                    }
                }
            }
            DateField("Date", date, { it?.let { d -> date = d } })
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                TimeField("Starts", start, { start = it }, Modifier.weight(1f))
                TimeField("Ends", end, { end = it }, Modifier.weight(1f))
            }
            SectionLabel("Marks")
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                NumField(mcqCount, { mcqCount = it }, "MCQ count", Modifier.weight(1f))
                NumField(mcqMarks, { mcqMarks = it }, "Marks each", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                NumField(wCount, { wCount = it }, "Written count", Modifier.weight(1f))
                NumField(wMarks, { wMarks = it }, "Marks each", Modifier.weight(1f))
            }
            NumField(negative, { negative = it }, "Negative mark per wrong")
            SectionLabel("Result")
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                NumField(correct, { correct = it }, "Correct", Modifier.weight(1f))
                NumField(wrong, { wrong = it }, "Wrong", Modifier.weight(1f))
                NumField(unanswered, { unanswered = it }, "Skipped", Modifier.weight(1f))
            }
            NumField(written, { written = it }, "Written marks obtained")
            NumField(manual, { manual = it }, "Manual score override")
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                NumField(rank, { rank = it }, "Rank", Modifier.weight(1f))
                NumField(participants, { participants = it }, "Participants", Modifier.weight(1f))
            }
            if (hasResult) {
                Panel(color = cs.primaryContainer, corner = 28.dp) {
                    Text("Live score", style = MaterialTheme.typography.labelMedium, color = cs.onPrimaryContainer.copy(alpha = 0.7f))
                    Text(
                        num(preview.finalScore) + " / " + num(preview.total) + (preview.percentage?.let { "  (" + num(it) + "%)" } ?: ""),
                        style = MaterialTheme.typography.headlineSmall, color = cs.onPrimaryContainer
                    )
                }
            }
            SectionLabel("Status")
            val statuses = listOf("upcoming", "completed", "missed", "archived")
            ConnectedGroup(listOf("Upcoming", "Done", "Missed", "Archive"), statuses.indexOf(status).coerceAtLeast(0), { status = statuses[it] })
            TField(notes, { notes = it }, "Notes", singleLine = false)
            error?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 6.dp)) }
            ExpressiveButton("Save exam", modifier = Modifier.fillMaxWidth(), onClick = {
                val mc = mcqCount.toIntOrNull() ?: 0
                val sum = (correct.toIntOrNull() ?: 0) + (wrong.toIntOrNull() ?: 0) + (unanswered.toIntOrNull() ?: 0)
                if (name.isBlank()) {
                    error = "Give the exam a name"
                } else if (mc > 0 && sum > mc) {
                    error = "Correct + wrong + skipped ($sum) is more than the MCQ count ($mc)"
                } else {
                    val finalStatus = if (hasResult && status == "upcoming") "completed" else status
                    Store.saveExam(
                        Exam(
                            id = existing?.id ?: newId(), name = name.trim(), type = type, date = date,
                            startTime = start, endTime = end, status = finalStatus,
                            mcqCount = mc, mcqMarks = parseNum(mcqMarks) ?: 0.0,
                            writtenCount = wCount.toIntOrNull() ?: 0, writtenMarks = parseNum(wMarks) ?: 0.0,
                            negative = parseNum(negative) ?: 0.0,
                            mcqCorrect = correct.toIntOrNull(), mcqWrong = wrong.toIntOrNull(),
                            mcqUnanswered = unanswered.toIntOrNull(),
                            writtenObtained = parseNum(written), manualScore = parseNum(manual),
                            rank = rank.toIntOrNull(), participants = participants.toIntOrNull(),
                            notes = notes.trim().ifEmpty { null }, configId = configId
                        )
                    )
                    nav.pop()
                }
            })
        }
    }
}

// ---------------------------------------------------------------------------
// Scoring templates
// ---------------------------------------------------------------------------

@Composable
fun ConfigsScreen() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    ScreenFrame(
        title = "Templates",
        subtitle = "Reusable scoring setups",
        onBack = { nav.pop() },
        overlay = {
            ExtendedFloatingActionButton(
                text = { Text("New template") },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                onClick = { nav.push(Route.ConfigEdit(null)) },
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        }
    ) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            if (Store.configs.isEmpty()) {
                item { EmptyState("No templates", "A template fills in marks and negative marking when you add an exam.") }
            }
            items(Store.configs, key = { it.id }) { c ->
                PressSurface({ nav.push(Route.ConfigEdit(c.id)) }, Modifier.fillMaxWidth().animateItem()) {
                    Column(Modifier.padding(18.dp)) {
                        Text(c.name, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            c.types.joinToString("  \u00B7  ") { cap(it.type) }.ifEmpty { "No exam types set" } +
                                if (c.negative > 0) "  \u00B7  -" + num(c.negative) + " per wrong" else "",
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ConfigEditScreen(id: String?) {
    val nav = LocalNav.current
    val existing = remember(id) { Store.configs.firstOrNull { it.id == id } }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var negative by remember { mutableStateOf(fs(existing?.negative?.takeIf { it > 0 })) }
    // 3 types x 4 fields: mcq count, mcq marks, written count, written marks
    val f = remember {
        mutableStateListOf<String>().also { l ->
            EXAM_TYPES.forEach { t ->
                val ct = existing?.forType(t)
                l.add(fi(ct?.mcqCount?.takeIf { it > 0 }))
                l.add(fs(ct?.mcqMarks?.takeIf { it > 0 }))
                l.add(fi(ct?.writtenCount?.takeIf { it > 0 }))
                l.add(fs(ct?.writtenMarks?.takeIf { it > 0 }))
            }
        }
    }
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme

    ScreenFrame(title = if (existing == null) "New template" else "Edit template", onBack = { nav.pop() }) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            TField(name, { name = it }, "Template name")
            NumField(negative, { negative = it }, "Negative mark per wrong")
            EXAM_TYPES.forEachIndexed { ti, t ->
                val tone = typeTone(t)
                Panel(color = tone.container.copy(alpha = 0.45f)) {
                    Text(cap(t), style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        NumField(f[ti * 4], { f[ti * 4] = it }, "MCQ count", Modifier.weight(1f))
                        NumField(f[ti * 4 + 1], { f[ti * 4 + 1] = it }, "Marks each", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        NumField(f[ti * 4 + 2], { f[ti * 4 + 2] = it }, "Written count", Modifier.weight(1f))
                        NumField(f[ti * 4 + 3], { f[ti * 4 + 3] = it }, "Marks each", Modifier.weight(1f))
                    }
                }
            }
            error?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodyMedium) }
            ExpressiveButton("Save template", modifier = Modifier.fillMaxWidth(), onClick = {
                if (name.isBlank()) {
                    error = "Give the template a name"
                } else {
                    val types = EXAM_TYPES.mapIndexedNotNull { ti, t ->
                        val a = f[ti * 4].toIntOrNull() ?: 0
                        val b = parseNum(f[ti * 4 + 1]) ?: 0.0
                        val c = f[ti * 4 + 2].toIntOrNull() ?: 0
                        val d = parseNum(f[ti * 4 + 3]) ?: 0.0
                        if (a == 0 && c == 0) null else ConfigType(t, a, b, c, d)
                    }
                    Store.saveConfig(Config(existing?.id ?: newId(), name.trim(), parseNum(negative) ?: 0.0, types))
                    nav.pop()
                }
            })
            if (existing != null) ExpressiveButton("Delete template", { confirm = true }, Modifier.fillMaxWidth(), kind = BtnKind.Danger)
        }
    }
    if (confirm && existing != null) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete this template?") },
            text = { Text("Exams that used it keep their marks.") },
            confirmButton = {
                TextButton(onClick = { confirm = false; Store.deleteConfig(existing.id); nav.pop() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

// ---------------------------------------------------------------------------
// Deadlines
// ---------------------------------------------------------------------------

@Composable
fun DeadlineRow(d: Deadline, modifier: Modifier = Modifier) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val tone = priorityTone(d.priority)
    val overdue = !d.done && (d.dueAt()?.isBefore(LocalDateTime.now()) ?: false)
    PressSurface({ nav.push(Route.DeadlineEdit(d.id)) }, modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 6.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = d.done, onCheckedChange = { Store.saveDeadline(d.copy(done = it)) })
            Column(Modifier.weight(1f)) {
                Text(
                    d.title, style = MaterialTheme.typography.titleMedium,
                    color = if (d.done) cs.onSurfaceVariant else cs.onSurface,
                    textDecoration = if (d.done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    prettyDate(d.dueDate) + (d.dueTime?.let { " \u00B7 " + prettyTime(it) } ?: "") + (if (overdue) " \u00B7 overdue" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (overdue) cs.error else cs.onSurfaceVariant
                )
            }
            Pill(cap(d.priority), tone.container, tone.onContainer)
        }
    }
}

@Composable
fun DeadlinesScreen() {
    val nav = LocalNav.current
    val list = Store.deadlines
    ScreenFrame(
        title = "Deadlines",
        subtitle = "${list.count { !it.done }} open",
        onBack = { nav.pop() },
        overlay = {
            ExtendedFloatingActionButton(
                text = { Text("New deadline") },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                onClick = { nav.push(Route.DeadlineEdit(null)) },
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        }
    ) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            if (list.isEmpty()) item { EmptyState("No deadlines", "Add one and it shows up on Home and the calendar.") }
            items(list, key = { it.id }) { d -> DeadlineRow(d, Modifier.animateItem()) }
        }
    }
}

@Composable
fun DeadlineEditScreen(id: String?) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val existing = remember(id) { Store.deadlines.firstOrNull { it.id == id } }
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var date by remember { mutableStateOf(existing?.dueDate ?: LocalDate.now().toString()) }
    var time by remember { mutableStateOf(existing?.dueTime) }
    var priority by remember { mutableStateOf(existing?.priority ?: "medium") }
    var category by remember { mutableStateOf(existing?.category ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    val prios = listOf("low", "medium", "high")

    ScreenFrame(title = if (existing == null) "New deadline" else "Edit deadline", onBack = { nav.pop() }) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            TField(title, { title = it }, "Title")
            DateField("Due date", date, { it?.let { d -> date = d } })
            TimeField("Due time (optional)", time, { time = it })
            SectionLabel("Priority")
            ConnectedGroup(listOf("Low", "Medium", "High"), prios.indexOf(priority).coerceAtLeast(0), { priority = prios[it] })
            TField(category, { category = it }, "Category (optional)")
            TField(notes, { notes = it }, "Notes (optional)", singleLine = false)
            error?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodyMedium) }
            ExpressiveButton("Save deadline", modifier = Modifier.fillMaxWidth(), onClick = {
                if (title.isBlank()) {
                    error = "Give the deadline a title"
                } else {
                    Store.saveDeadline(
                        Deadline(
                            id = existing?.id ?: newId(), title = title.trim(), dueDate = date, dueTime = time,
                            priority = priority, category = category.trim().ifEmpty { null },
                            notes = notes.trim().ifEmpty { null }, done = existing?.done ?: false
                        )
                    )
                    nav.pop()
                }
            })
            if (existing != null) {
                ExpressiveButton("Delete deadline", { Store.deleteDeadline(existing.id); nav.pop() }, Modifier.fillMaxWidth(), kind = BtnKind.Danger)
            }
        }
    }
}
