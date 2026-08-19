package com.mytvs.dashcam.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mytvs.dashcam.model.Check
import com.mytvs.dashcam.model.ConnState
import com.mytvs.dashcam.model.Transfer
import com.mytvs.dashcam.net.Thumbs

/** Shared timings so every surface in the app accelerates and settles the same way. */
object Motion {
    const val FAST = 160
    const val NORMAL = 280
    val settle = spring<Float>(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)
}

val ScreenPad = 16.dp
val Gap = 10.dp

// ---- loading ------------------------------------------------------------

/** Sweeping highlight used for skeletons, so a slow camera looks busy rather than broken. */
@Composable
fun shimmerBrush(): Brush {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "sweep",
    )
    val base = MaterialTheme.colorScheme.surfaceVariant
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    return Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(progress * 900f - 300f, 0f),
        end = Offset(progress * 900f + 300f, 300f),
    )
}

@Composable
fun Skeleton(height: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(MaterialTheme.shapes.medium)
            .background(shimmerBrush())
    )
}

@Composable
fun SkeletonList(count: Int = 4, height: Dp = 84.dp) {
    Column(verticalArrangement = Arrangement.spacedBy(Gap)) {
        repeat(count) { Skeleton(height) }
    }
}

// ---- status indicators --------------------------------------------------

/** REC / EMERGENCY / IDLE badge. The dot breathes only while the camera is actually recording. */
@Composable
fun RecordingPill(recording: Boolean, emergency: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (label, color) = when {
        emergency -> "EMERGENCY" to scheme.error
        recording -> "REC" to scheme.primary
        else -> "IDLE" to scheme.onSurfaceVariant
    }
    val transition = rememberInfiniteTransition(label = "rec")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(750, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    val live = recording || emergency

    Row(
        modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = if (live) pulse else 0.5f))
        )
        Spacer(Modifier.width(7.dp))
        Text(label, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
    }
}

/** Four ascending bars, filled to [bars]. Explains a stuttering stream at a glance. */
@Composable
fun SignalBars(bars: Int, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary) {
    val dim = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
    Canvas(modifier.size(width = 22.dp, height = 16.dp)) {
        val slot = size.width / 4f
        val barWidth = slot * 0.55f
        repeat(4) { i ->
            val h = size.height * (0.32f + 0.23f * i)
            drawRoundRect(
                color = if (i < bars) tint else dim,
                topLeft = Offset(i * slot, size.height - h),
                size = Size(barWidth, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2),
            )
        }
    }
}

/** Animated storage ring. Turns amber then red as the card fills. */
@Composable
fun StorageRing(fraction: Float, modifier: Modifier = Modifier, label: String, sub: String) {
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "storage",
    )
    val scheme = MaterialTheme.colorScheme
    val arcColor = when {
        animated > 0.92f -> scheme.error
        animated > 0.75f -> scheme.tertiary
        else -> scheme.primary
    }
    val track = scheme.onSurfaceVariant.copy(alpha = 0.18f)

    Box(modifier.size(132.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 14f, cap = StrokeCap.Round)
            val inset = stroke.width / 2 + 6f
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            drawArc(
                color = track, startAngle = 135f, sweepAngle = 270f, useCenter = false,
                topLeft = Offset(inset, inset), size = arcSize, style = stroke,
            )
            drawArc(
                color = arcColor, startAngle = 135f, sweepAngle = 270f * animated, useCenter = false,
                topLeft = Offset(inset, inset), size = arcSize, style = stroke,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${(animated * 100).toInt()}%", style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}

// ---- structure ----------------------------------------------------------

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier.padding(top = 8.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
fun StatRow(key: String, value: String, highlight: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            key, Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value.ifBlank { "—" },
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, hint: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(46.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ConfirmDialog(title: String, body: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---- connection + transfer ---------------------------------------------

/** Slides in when the link wobbles, so a stalled screen always has a reason attached. */
@Composable
fun ConnectionBanner(conn: ConnState, onReconnect: () -> Unit) {
    AnimatedVisibility(
        visible = conn == ConnState.Reconnecting || conn == ConnState.Failed,
        enter = expandVertically(tween(Motion.NORMAL)) + fadeIn(),
        exit = shrinkVertically(tween(Motion.FAST)) + fadeOut(),
    ) {
        val failed = conn == ConnState.Failed
        Card(
            Modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 6.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (failed) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh
            ),
        ) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (failed) Icons.Filled.ErrorOutline else Icons.Filled.Warning, null,
                    tint = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (failed) "Lost the camera." else "Reconnecting to the camera…",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (failed) TextButton(onClick = onReconnect) { Text("Retry") }
            }
        }
    }
}

/** The single active download/merge, with a cancel affordance. */
@Composable
fun TransferCard(transfer: Transfer, onCancel: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(transfer.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        transfer.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("${transfer.percent}%", style = MaterialTheme.typography.titleMedium)
                if (transfer.cancellable) {
                    IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, "cancel") }
                }
            }
            Spacer(Modifier.height(8.dp))
            val animated by animateFloatAsState(
                targetValue = transfer.percent / 100f,
                animationSpec = tween(Motion.NORMAL),
                label = "transfer",
            )
            LinearProgressIndicator(
                progress = { animated },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            )
        }
    }
}

@Composable
fun CheckRow(check: Check) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Icon(
            if (check.ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
            null,
            Modifier.size(18.dp),
            tint = if (check.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(check.name, style = MaterialTheme.typography.bodyMedium)
            Text(
                check.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---- media --------------------------------------------------------------

/** Thumbnail pulled from the video itself, fading in once decoded. */
@Composable
fun VideoThumb(source: String, modifier: Modifier = Modifier, width: Dp = 96.dp, height: Dp = 58.dp) {
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = source) {
        value = Thumbs.get(source)
    }
    val alpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(Motion.NORMAL),
        label = "thumb",
    )
    Box(
        modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bmp.asImageBitmap(), "thumbnail",
                Modifier.fillMaxSize().alpha(alpha),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                Icons.Filled.Movie, null, Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
