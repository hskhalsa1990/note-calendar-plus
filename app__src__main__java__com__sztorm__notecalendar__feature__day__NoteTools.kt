package com.sztorm.notecalendar.feature.day

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.CalendarContract
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

private fun toast(context: Context, message: String) =
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

@Composable
private fun Tool(label: String, color: Color, onClick: () -> Unit) =
    Text(label, color = color, modifier = Modifier.clickable(onClick = onClick).padding(10.dp))

private fun insert(value: TextFieldValue, add: String): TextFieldValue {
    val start = value.selection.min
    val text = value.text.replaceRange(start, value.selection.max, add)
    return TextFieldValue(text, TextRange(start + add.length))
}

private fun toggleTick(value: TextFieldValue): TextFieldValue {
    val cursor = value.selection.min
    val start = value.text.lastIndexOf('\n', cursor - 1).let { if (cursor == 0) 0 else it + 1 }
    val mark = value.text.getOrNull(start)
    val next = when (mark) {
        '☐' -> "☑"
        '☑' -> "☐"
        else -> return value
    }
    return value.copy(text = value.text.replaceRange(start, start + 1, next))
}

/** Tools shown while a note is being written. */
@Composable
fun NoteEditTools(value: TextFieldValue, color: Color, onChange: (TextFieldValue) -> Unit) {
    val context = LocalContext.current
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val words = it.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (it.resultCode == Activity.RESULT_OK && words != null) onChange(insert(value, "$words "))
    }
    fun speak(language: String) {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        runCatching { voice.launch(intent) }.onFailure { toast(context, "Voice typing not available") }
    }
    Row(Modifier.fillMaxWidth().padding(end = 32.dp).horizontalScroll(rememberScrollState())) {
        Tool("🎤 ਪੰਜਾਬੀ", color) { speak("pa-IN") }
        Tool("🎤 English", color) { speak("en-IN") }
        Tool("☐ Item", color) { onChange(insert(value, "\n☐ ")) }
        Tool("☑ Tick", color) { onChange(toggleTick(value)) }
        Tool("Daily plan", color) { onChange(insert(value, "Daily plan\n☐ \n☐ \n☐ \n")) }
        Tool("Meeting", color) { onChange(insert(value, "Meeting\nWith: \nPoints: \nNext steps: \n")) }
        Tool("Study", color) { onChange(insert(value, "Study\nTopic: \nNotes: \nRevise: \n")) }
        Tool("#Work", color) { onChange(insert(value, " #Work")) }
        Tool("#Personal", color) { onChange(insert(value, " #Personal")) }
    }
}

private fun addToCalendar(context: Context, date: LocalDate, text: String, rule: String?) {
    val start = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val intent = Intent(Intent.ACTION_INSERT)
        .setData(CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, text.lineSequence().first().take(60))
        .putExtra(CalendarContract.Events.DESCRIPTION, text)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 86_400_000L)
        .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
    if (rule != null) intent.putExtra(CalendarContract.Events.RRULE, rule)
    runCatching { context.startActivity(intent) }.onFailure { toast(context, "No calendar app found") }
}

@Suppress("DEPRECATION")
private fun writePdf(context: Context, uri: Uri, content: String) {
    val paint = TextPaint().apply { textSize = 14f; isAntiAlias = true }
    val layout = StaticLayout(content, paint, 515, Layout.Alignment.ALIGN_NORMAL, 1.2f, 0f, false)
    val document = PdfDocument()
    var line = 0
    var number = 1
    while (line < layout.lineCount) {
        val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, number++).create())
        val top = layout.getLineTop(line)
        var end = line + 1
        while (end < layout.lineCount && layout.getLineBottom(end) - top <= 762) end++
        page.canvas.translate(40f, 40f - top)
        page.canvas.clipRect(0, top, 515, layout.getLineBottom(end - 1))
        layout.draw(page.canvas)
        document.finishPage(page)
        line = end
    }
    context.contentResolver.openOutputStream(uri)?.use { document.writeTo(it) }
    document.close()
}

/** Tools shown under a saved note. */
@Composable
fun NoteViewTools(date: LocalDate, text: String, color: Color) {
    val context = LocalContext.current
    val speech = remember { arrayOfNulls<TextToSpeech>(1) }
    DisposableEffect(Unit) { onDispose { speech[0]?.shutdown() } }
    val pdf = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            runCatching { writePdf(context, uri, "$date\n\n$text") }
                .onSuccess { toast(context, "PDF saved") }
                .onFailure { toast(context, "PDF failed") }
        }
    }
    fun say() {
        speech[0]?.shutdown()
        speech[0] = TextToSpeech(context.applicationContext) { status ->
            val engine = speech[0]
            if (status == TextToSpeech.SUCCESS && engine != null) {
                val gurmukhi = text.any { it in '\u0A00'..'\u0A7F' }
                engine.language = if (gurmukhi) Locale("pa", "IN") else Locale("en", "IN")
                engine.speak(text.take(3900), TextToSpeech.QUEUE_FLUSH, null, "note")
            }
        }
    }
    val words = text.trim().split(Regex("\\s+")).size
    Text("Words: $words  Characters: ${text.length}", color = color, modifier = Modifier.padding(10.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Tool("🔊 Read", color) { say() }
        Tool("Stop", color) { speech[0]?.stop() }
        Tool("Copy", color) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Note", text))
            toast(context, "Copied")
        }
        Tool("Share", color) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "$date\n$text")
            context.startActivity(Intent.createChooser(send, "Share"))
        }
        Tool("PDF", color) { pdf.launch("note-$date.pdf") }
        Tool("Calendar", color) { addToCalendar(context, date, text, null) }
        Tool("Weekly", color) { addToCalendar(context, date, text, "FREQ=WEEKLY") }
        Tool("Yearly", color) { addToCalendar(context, date, text, "FREQ=YEARLY") }
    }
}
