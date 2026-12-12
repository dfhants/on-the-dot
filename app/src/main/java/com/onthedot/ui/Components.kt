package com.onthedot.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onthedot.domain.Format
import com.onthedot.domain.Lines
import com.onthedot.domain.Preset
import kotlinx.coroutines.delay

@Composable
fun rememberElapsedTicker(periodMs: Long = 200): Long {
    val v by produceState(SystemClock.elapsedRealtime()) {
        while (true) {
            delay(periodMs)
            value = SystemClock.elapsedRealtime()
        }
    }
    return v
}

@Composable
fun LineDot(lineId: String) {
    Box(
        Modifier.size(12.dp).background(Color(Lines.colour(lineId)), CircleShape)
            // Keeps the Northern line's black visible in dark mode.
            .border(0.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
    )
}

/** The From and To with a small, faint arrow between them. Screen readers say "Stockwell to Moorgate". */
@Composable
fun TripName(trip: Preset, modifier: Modifier = Modifier) {
    val arrow = InlineTextContent(Placeholder(14.sp, 14.sp, PlaceholderVerticalAlign.TextCenter)) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.fillMaxSize(),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
        )
    }
    Text(
        buildAnnotatedString {
            append("${Format.stationName(trip.stationName)} ")
            appendInlineContent("arrow", "to")
            append(" ${Format.stationName(trip.destinationName)}")
        },
        modifier, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
        inlineContent = mapOf("arrow" to arrow),
    )
}

/** Pink when the last refresh failed or the times are out of date (red is hard to see on the blue header). */
@Composable
fun RefreshButton(bad: Boolean, onRefresh: () -> Unit) {
    IconButton(onClick = onRefresh) {
        Icon(Icons.Default.Refresh, "Refresh", tint = if (bad) Color(0xFFFF9C94) else LocalContentColor.current)
    }
}

/** Fades a horizontal list out at whichever end has more to scroll to. */
fun Modifier.fadingEdges(state: LazyListState, width: Dp = 48.dp): Modifier =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        val w = width.toPx().coerceAtMost(size.width / 2)
        if (state.canScrollBackward) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = w),
                size = Size(w, size.height), blendMode = BlendMode.DstIn,
            )
        }
        if (state.canScrollForward) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
                topLeft = Offset(size.width - w, 0f), size = Size(w, size.height), blendMode = BlendMode.DstIn,
            )
        }
    }
