package app.grapheneos.pdfviewer.study

import android.graphics.ImageDecoder
import android.os.Build
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ocr.OcrEngine
import app.grapheneos.pdfviewer.ui.FullScreenPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** The photo as an upright JPEG no larger than OCR needs, or null when it cannot be read. */
private fun readPhoto(context: android.content.Context, uri: Uri): ByteArray? {
    val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        // Unlike BitmapFactory, this turns a camera photo the way it was taken.
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            var sample = 1
            while (maxOf(info.size.width, info.size.height) / sample > 3000) sample *= 2
            decoder.setTargetSampleSize(sample)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 })
        } ?: return null
    }
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
}

private class Analysis(val questions: List<String>, val pages: List<List<LecturePage>>) {
    val frequent = StudyLogic.mostAsked(pages.map { it.firstOrNull() })
}

/**
 * Questions of earlier exams, typed, pasted or photographed: for each one, where the lectures
 * answer it, and which pages are asked about most.
 */
@Composable
fun PastExamScreen(subject: Subject, onOpen: (LecturePage) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    var analysis by remember { mutableStateOf<Analysis?>(null) }

    val photos = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        message = null
        scope.launch {
            for (uri in uris) {
                val image = withContext(Dispatchers.IO) { runCatching { readPhoto(context, uri) }.getOrNull() }
                val lines = image?.let { OcrEngine.recognize(context, it) }
                if (lines.isNullOrEmpty()) {
                    message = R.string.ai_ocr_empty
                } else {
                    text = (text + "\n" + lines.joinToString("\n") { it.text }).trim()
                }
            }
            busy = false
        }
    }

    fun analyze() {
        busy = true
        message = null
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                val lectures = loadLectures(context, subject)
                if (lectures.all { it.pages.isEmpty() }) {
                    null
                } else {
                    val questions = StudyLogic.splitQuestions(text)
                    Analysis(questions, questions.map { StudyLogic.bestPages(it, lectures, 3) })
                }
            }
            analysis = result
            message = when {
                result == null -> R.string.past_exam_no_text
                result.questions.isEmpty() -> R.string.past_exam_no_questions
                else -> null
            }
            busy = false
        }
    }

    FullScreenPanel(stringResource(R.string.past_exam_title), onDismiss) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(stringResource(R.string.past_exam_hint)) },
            modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { photos.launch(arrayOf("image/*")) }, enabled = !busy) {
                Text(stringResource(R.string.past_exam_photo))
            }
            Button(onClick = ::analyze, enabled = !busy && text.isNotBlank()) {
                Text(stringResource(if (busy) R.string.past_exam_working else R.string.past_exam_analyze))
            }
        }
        message?.let { Text(stringResource(it)) }
        val result = analysis ?: return@FullScreenPanel
        LazyColumn(Modifier.fillMaxSize()) {
            if (result.frequent.isNotEmpty()) {
                item { Text(stringResource(R.string.past_exam_frequent), style = MaterialTheme.typography.titleMedium) }
                itemsIndexed(result.frequent.take(8)) { _, (page, count) ->
                    PageLink(page, "× $count", onOpen)
                }
            }
            itemsIndexed(result.questions) { i, question ->
                Column(Modifier.padding(top = 14.dp)) {
                    Text(question, maxLines = 6, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    if (result.pages[i].isEmpty()) Text(stringResource(R.string.past_exam_not_found))
                    result.pages[i].forEach { PageLink(it, "", onOpen) }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun PageLink(page: LecturePage, extra: String, onOpen: (LecturePage) -> Unit) {
    Text(
        "${page.name} · ${stringResource(R.string.page_short, page.page)} $extra",
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().clickable { onOpen(page) }.padding(vertical = 8.dp)
    )
}
