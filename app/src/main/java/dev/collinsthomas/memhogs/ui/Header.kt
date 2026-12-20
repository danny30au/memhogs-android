package dev.collinsthomas.memhogs.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.collinsthomas.memhogs.R
import dev.collinsthomas.memhogs.mem.Kibibytes
import kotlin.math.ceil
import kotlin.math.roundToLong

@Composable
internal fun Header(
    snapshot: UiSnapshot?,
    gauge: Gauge?,
    refreshing: Boolean,
    live: Boolean,
    showLive: Boolean,
    motion: Boolean,
    onRefresh: () -> Unit,
    onToggleLive: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Pac(size = 20.dp, chomping = motion && (refreshing || live))
        Spacer(Modifier.width(8.dp))
        MemoryBits(active = refreshing || live, motion = motion)
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.app_name),
            fontFamily = Mono,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            color = Palette.Amber,
        )
        Spacer(Modifier.weight(1f))
        if (showLive) {
            LiveChip(live, motion, onToggleLive)
            Spacer(Modifier.width(14.dp))
        }
        RefreshGlyph(refreshing, motion, onRefresh)
    }

    when {
        snapshot != null -> {
            RamGauge(usedFraction = snapshot.usedFraction, motion = motion)
            SnapshotUsageLine(snapshot = snapshot, motion = motion)
        }
        gauge != null -> {
            val used = gauge.total - gauge.avail
            RamGauge(usedFraction = used.fractionOf(gauge.total), motion = motion)
            Text(
                stringResource(
                    R.string.header_used,
                    humanReadableKb(used.toKibibytes()),
                    humanReadableKb(gauge.total.toKibibytes()),
                ),
                fontFamily = Mono,
                fontSize = 12.sp,
                color = Palette.Dim,
                modifier = Modifier.padding(top = 7.dp, bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun SnapshotUsageLine(snapshot: UiSnapshot, motion: Boolean) {
    var startKb by remember { mutableLongStateOf(snapshot.used.value) }
    var targetKb by remember { mutableLongStateOf(snapshot.used.value) }
    val progress = remember { Animatable(1f) }

    LaunchedEffect(snapshot.used, motion) {
        val nextKb = snapshot.used.value
        if (!motion || nextKb == targetKb) {
            startKb = nextKb
            targetKb = nextKb
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        startKb = startKb + ((targetKb - startKb) * progress.value).roundToLong()
        targetKb = nextKb
        progress.snapTo(0f)
        progress.animateTo(1f, tween(900))
    }

    val displayedKb = Kibibytes(startKb + ((targetKb - startKb) * progress.value).roundToLong())
    Text(
        pluralStringResource(
            R.plurals.header_used_with_processes,
            snapshot.processCount,
            humanReadableKb(displayedKb),
            snapshot.totalText,
            snapshot.processCount,
        ),
        fontFamily = Mono,
        fontSize = 12.sp,
        color = Palette.Dim,
        modifier = Modifier.padding(top = 7.dp, bottom = 8.dp),
    )
}

@Composable
private fun LiveChip(live: Boolean, motion: Boolean, onToggle: () -> Unit) {
    val color = if (live) Palette.Green else Palette.Dim
    val pulseAlpha: State<Float>? = if (live && motion) {
        val transition = rememberInfiniteTransition(label = "live")
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
            label = "pulse",
        )
    } else {
        null
    }
    Row(
        Modifier
            .clickable(onClick = onToggle)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(7.dp)
                .graphicsLayer {
                    alpha = pulseAlpha?.value ?: if (live) 1f else 0.5f
                }
                .background(color, CircleShape),
        )
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.live), fontFamily = Mono, fontSize = 13.sp, color = color)
    }
}

@Composable
private fun RefreshGlyph(refreshing: Boolean, motion: Boolean, onRefresh: () -> Unit) {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(refreshing, motion) {
        when {
            refreshing && motion -> angle.spinForever()
            motion -> angle.settleAtNextFullTurn()
            else -> angle.snapTo(0f)
        }
    }
    Icon(
        Icons.Filled.Refresh,
        contentDescription = stringResource(R.string.refresh),
        tint = if (refreshing) Palette.Amber else Palette.Dim,
        modifier = Modifier
            .clickable(enabled = !refreshing, onClick = onRefresh)
            .padding(8.dp)
            .size(22.dp)
            .graphicsLayer { rotationZ = angle.value },
    )
}

private const val FULL_TURN_DEGREES = 360f

private suspend fun Animatable<Float, AnimationVector1D>.spinForever() {
    while (true) {
        animateTo(value + FULL_TURN_DEGREES, tween(750, easing = LinearEasing))
    }
}

private suspend fun Animatable<Float, AnimationVector1D>.settleAtNextFullTurn() {
    if (value == 0f) return
    animateTo(ceil(value / FULL_TURN_DEGREES) * FULL_TURN_DEGREES, tween(400))
    snapTo(0f)
}
