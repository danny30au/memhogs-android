package dev.collinsthomas.memhogs.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.collinsthomas.memhogs.R

@Composable
internal fun SetupScreen(
    shizukuInstalled: Boolean,
    motion: Boolean,
    onOpenShizuku: () -> Unit,
    onGetShizuku: () -> Unit,
    onRetry: () -> Unit,
) {
    val setupError = stringResource(R.string.setup_error)
    val setupExplanation = stringResource(R.string.setup_explanation)
    val setupSteps = stringResource(R.string.setup_steps)
    val playStoreNote = if (!shizukuInstalled) stringResource(R.string.setup_play_store_note) else null
    val lines = remember(setupError, setupExplanation, setupSteps, playStoreNote) {
        buildList {
            add(TermLine("$ memhogs", Palette.Green))
            add(TermLine(setupError, Palette.Red, 260))
            add(BlankLine)
            addAll(termParagraph(setupExplanation, Palette.Text, pauseAfter = 200))
            add(BlankLine)
            addAll(termParagraph(setupSteps, Palette.Text, pauseAfter = 200, linePause = 60))
            if (playStoreNote != null) {
                add(BlankLine)
                addAll(termParagraph(playStoreNote, Palette.Dim, pauseAfter = 120))
            }
        }
    }
    TypedTerminal(lines, motion, Modifier.padding(top = 14.dp)) {
        if (shizukuInstalled) {
            TermButton(stringResource(R.string.setup_open_shizuku), onClick = onOpenShizuku)
        } else {
            TermButton(stringResource(R.string.setup_get_shizuku), onClick = onGetShizuku)
        }
        TermButton(stringResource(R.string.setup_check_again), accent = Palette.Dim, onClick = onRetry)
    }
}

@Composable
internal fun PermissionScreen(motion: Boolean, onRequestPermission: () -> Unit) {
    val status = stringResource(R.string.permission_status)
    val explanation = stringResource(R.string.permission_explanation)
    val lines = remember(status, explanation) {
        buildList {
            add(TermLine("$ shizuku status", Palette.Green))
            add(TermLine(status, Palette.Amber, 200))
            add(BlankLine)
            addAll(termParagraph(explanation, Palette.Text, pauseAfter = 150))
        }
    }
    TypedTerminal(lines, motion, Modifier.padding(top = 14.dp)) {
        TermButton(stringResource(R.string.permission_grant), onClick = onRequestPermission)
    }
}

@Composable
internal fun ErrorScreen(error: String, hint: String?, motion: Boolean, onRetry: () -> Unit) {
    val errorLine = stringResource(R.string.error_line, error)
    val lines = remember(errorLine, hint) {
        buildList {
            add(TermLine(errorLine, Palette.Red, 150))
            if (hint != null) {
                add(BlankLine)
                addAll(termParagraph(hint, Palette.Text, pauseAfter = 150))
            }
        }
    }
    TypedTerminal(lines, motion, Modifier.padding(top = 14.dp)) {
        TermButton(stringResource(R.string.error_retry), onClick = onRetry)
    }
}
