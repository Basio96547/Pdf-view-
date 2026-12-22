package app.grapheneos.pdfviewer.study

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.search.SearchIndex
import app.grapheneos.pdfviewer.ui.FullScreenPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * What to read each day until the exam, from where each lecture was left. It is worked out again
 * every time, so falling behind or getting ahead rearranges the days left.
 */
@Composable
fun PlanScreen(
    subject: Subject,
    onChange: (Subject) -> Unit,
    onOpen: (LecturePage) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val today = LocalDate.now().toEpochDay()
    val daysLeft = (subject.examDay - today).toInt()
    var input by rememberSaveable { mutableStateOf("") }
    val unread by produceState<List<Reading>?>(null, subject) {
        value = withContext(Dispatchers.IO) {
            val index = SearchIndex.get(context)
            subject.lectures.mapNotNull { lecture ->
                val progress = ReadingProgress.get(context, lecture.key)
                val pages = progress?.pages?.takeIf { it > 0 } ?: index.pageTexts(lecture.key).size
                // The page the reader stopped on counts as read once it is past the first.
                val from = progress?.page?.takeIf { it > 1 }?.plus(1) ?: 1
                if (pages >= from) Reading(lecture.name, lecture.key, from, pages) else null
            }
        }
    }

    FullScreenPanel(stringResource(R.string.plan_title), onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { value -> input = value.filter { it.isDigit() }.take(3) },
                label = { Text(stringResource(R.string.plan_days_until)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                enabled = (input.toIntOrNull() ?: 0) > 0,
                onClick = {
                    onChange(subject.copy(examDay = today + input.toInt()))
                    input = ""
                }
            ) { Text(stringResource(R.string.action_save_short)) }
        }
        val left = unread ?: return@FullScreenPanel
        if (daysLeft <= 0) {
            Text(stringResource(R.string.plan_set_date))
            return@FullScreenPanel
        }
        Text(stringResource(R.string.plan_summary, daysLeft, left.sumOf { it.count }))
        LazyColumn(Modifier.fillMaxSize()) {
            items(StudyLogic.plan(left, daysLeft)) { day ->
                val date = DateUtils.formatDateTime(
                    context,
                    System.currentTimeMillis() + day.day * DateUtils.DAY_IN_MILLIS,
                    DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE
                )
                Text(date, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                if (day.isReview) Text(stringResource(R.string.plan_review))
                for (reading in day.readings) {
                    Text(
                        "${reading.name}: " + stringResource(R.string.plan_pages, reading.from, reading.to),
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpen(LecturePage(reading.key, reading.name, reading.from)) }
                            .padding(vertical = 6.dp)
                    )
                }
                HorizontalDivider()
            }
        }
    }
}
