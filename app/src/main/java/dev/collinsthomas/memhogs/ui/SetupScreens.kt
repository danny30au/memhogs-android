package dev.collinsthomas.memhogs.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.collinsthomas.memhogs.R

@Composable
internal fun RootRequiredScreen(motion: Boolean, onRetry: () -> Unit) {
    val setupError = stringResource(R.string.setup_error)
    val setupExplanation = stringResource(R.string.setup_explanation)
    val setupSteps = stringResource(R.string.setup_steps)
    val lines = remember(setupError, setupExplanation, setupSteps) {
        buildList {
            add(TermLine("$ memhogs", Palette.Green))
            add(TermLine(setupError, Palette.Red, 260))
            add(BlankLine)
            addAll(termParagraph(setupExplanation, Palette.Text, pauseAfter = 200))
            add(BlankLine)
            addAll(termParagraph(setupSteps, Palette.Text, pauseAfter = 200, linePause = 60))
        }
    }
    TypedTerminal(lines, motion, Modifier.padding(top = 14.dp)) {
        TermButton(stringResource(R.string.error_retry), onClick = onRetry)
    }
}

@Composable
internal fun ErrorScreen(error: String, motion: Boolean, onRetry: () -> Unit) {
    val errorLine = stringResource(R.string.error_line, error)
    val lines = remember(errorLine) {
        listOf(TermLine(errorLine, Palette.Red, 150))
    }
    TypedTerminal(lines, motion, Modifier.padding(top = 14.dp)) {
        TermButton(stringResource(R.string.error_retry), onClick = onRetry)
    }
}
