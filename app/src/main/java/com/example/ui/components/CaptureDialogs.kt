package com.example.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.data.local.CaptureDraft

/** Asks before the recorder throws away speech or photos. */
@Composable
fun DiscardCaptureDialog(onKeepRecording: () -> Unit, onSave: () -> Unit, onDiscard: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeepRecording,
        title = { Text("ضبط دور ریخته شود؟") },
        text = { Text("متن، صدا و عکس‌های این ضبط هنوز ذخیره نشده‌اند.") },
        confirmButton = {
            TextButton(onClick = onSave, modifier = Modifier.testTag("discard_dialog_save")) {
                Text("ذخیره گزارش")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDiscard, modifier = Modifier.testTag("discard_dialog_discard")) {
                    Text("دور ریختن", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onKeepRecording) { Text("ادامه ضبط") }
            }
        }
    )
}

/** Offers a recording that was cut short when the app closed. */
@Composable
fun RecoverDraftDialog(draft: CaptureDraft, onRecover: () -> Unit, onDiscard: () -> Unit) {
    AlertDialog(
        // Only an explicit choice may drop the recording.
        onDismissRequest = {},
        title = { Text("یک ضبط ذخیره‌نشده پیدا شد") },
        text = {
            val preview = draft.transcript.take(140).ifBlank { "بدون متن" }
            Text("برنامه پیش از ذخیره این ضبط بسته شد (${draft.photos.size} تصویر):\n\n$preview")
        },
        confirmButton = {
            TextButton(onClick = onRecover, modifier = Modifier.testTag("recover_draft_button")) {
                Text("بازیابی گزارش")
            }
        },
        dismissButton = {
            TextButton(onClick = onDiscard) {
                Text("حذف", color = MaterialTheme.colorScheme.error)
            }
        }
    )
}
