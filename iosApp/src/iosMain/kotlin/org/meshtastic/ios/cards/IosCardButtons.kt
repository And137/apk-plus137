/*
 * Copyright (c) 2026-2027 Meshtastic LLC
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
@file:Suppress("MagicNumber")

package org.meshtastic.ios.cards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.repository.FirmwareUpdateStatusRepository
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.fwplus_slot_card
import org.meshtastic.core.resources.fwplus_slot_close
import org.meshtastic.core.resources.fwplus_slot_locked_update
import org.meshtastic.core.ui.util.rememberShowToast
import platform.UIKit.UIApplication
import platform.UIKit.UIDevice
import platform.UIKit.UIScreen
import platform.UIKit.UIUserInterfaceIdiomPad
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

// The same look as Android's SlotBar.kt (androidApp), which cannot be shared from there.
private val ConnectedColor = Color(0xFF4CAF50)
private val ConnectingColor = Color(0xFFFFB300)
private val RailButtonHeight = 44.dp
private val LedSize = 9.dp
private val CurrentBorderWidth = 1.5.dp
private val ButtonCorner = 8.dp
private const val LOCKED_ALPHA = 0.4f

/** The margin around and between the strip's buttons. */
private val StripGap = 4.dp

/**
 * The strip's height: the same as the tab icon row above it (48dp), so the two read as one bar. On an iPhone the tab
 * row then reaches a little into the screen's rounded corners, which it may.
 */
private val StripHeight = 48.dp

/**
 * apk-plus137 multi-node cards on iOS: three equal buttons, one per card, as on Android. A card without a connection is
 * "Node N"; a connected one shows its node's short name. The dot is the card's LED: grey = not open (a tap opens a new
 * card), amber = connecting, green = connected. A long press closes an open card. [vertical] lays them out one under
 * another for a tablet's navigation rail.
 */
@Composable
fun IosCardButtons(modifier: Modifier = Modifier, vertical: Boolean = false) {
    val openCards by IosCardHost.openCards.collectAsState()
    val haptics = LocalHapticFeedback.current
    val activeSlot by IosCardHost.activeSlot.collectAsState()
    // As on Android (SlotBar.kt): the firmware screen belongs to the current card, and leaving the card mid-update
    // disposes it with its transfer, so the other cards stay shut until the update ends. The buttons are composed in
    // the current card's Koin context, so this is that card's repository.
    val updating by rememberFirmwareUpdating()
    val showToast = rememberShowToast()
    val toastScope = rememberCoroutineScope()
    val lockedMessage = stringResource(Res.string.fwplus_slot_locked_update)

    // Phone: the buttons fill the strip at the very bottom of the screen, under the home indicator (the bar leaves that
    // inset to them, see LocalBottomBarExtraFillsBottomInset), and the outer buttons round their outer bottom corner
    // along the screen's.
    val cornerRadius = remember { screenCornerRadius() }
    val stripHeight = StripHeight
    val curveInset = curveInset(cornerRadius - StripGap, stripHeight - StripGap)

    val buttons: @Composable ((Float) -> Modifier) -> Unit = { buttonModifier ->
        for (slot in 1..IosCardHost.MAX_CARDS) {
            val card = openCards[slot]
            val status by remember(card) { card?.status ?: flowOf(null) }.collectAsState(initial = null)
            val current = slot == activeSlot
            // Any open card can be closed, on screen or not; the last one open only disconnects its node (see
            // IosCardHost.close).
            val closable = card != null
            val state = status?.state
            val outer = !vertical && (slot == 1 || slot == IosCardHost.MAX_CARDS)
            CardButton(
                label =
                status?.nodeName?.takeIf { state == ConnectionState.Connected }
                    ?: stringResource(Res.string.fwplus_slot_card, slot),
                led = if (card != null) state ?: ConnectionState.Disconnected else null,
                current = current,
                locked = updating && !current,
                onClick = {
                    when {
                        current -> Unit
                        updating -> toastScope.launch { showToast(lockedMessage) }
                        else -> IosCardHost.show(slot)
                    }
                },
                onLongClickLabel = if (closable && !updating) stringResource(Res.string.fwplus_slot_close) else null,
                onLongClick =
                if (closable && !updating) {
                    {
                        // Felt the moment the press counts, so a press iOS's home gesture swallowed is told apart.
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        IosCardHost.close(slot)
                    }
                } else {
                    null
                },
                vertical = vertical,
                shape = if (vertical) RoundedCornerShape(ButtonCorner) else stripShape(slot, cornerRadius),
                curveStart = if (slot == 1 && outer) curveInset else 0.dp,
                curveEnd = if (slot == IosCardHost.MAX_CARDS && outer) curveInset else 0.dp,
                modifier =
                buttonModifier(stripWeight(outer, vertical, curveInset))
                    .height(if (vertical) RailButtonHeight else stripHeight - StripGap),
            )
        }
    }
    if (vertical) {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons { Modifier.fillMaxWidth() }
        }
    } else {
        Row(
            modifier = modifier.height(stripHeight).padding(start = StripGap, end = StripGap, bottom = StripGap),
            horizontalArrangement = Arrangement.spacedBy(StripGap),
        ) {
            buttons { Modifier.weight(it) }
        }
    }
}

/** Whether the current card is updating its node's firmware (the buttons are composed in its Koin context). */
@Composable
private fun rememberFirmwareUpdating(): State<Boolean> {
    val firmwareStatus = koinInject<FirmwareUpdateStatusRepository>()
    return remember(firmwareStatus) {
        combine(firmwareStatus.progress, firmwareStatus.status) { progress, status ->
            progress != null || status.isOtaUpdateActive
        }
    }
        .collectAsState(initial = false)
}

/** The outer buttons' share of the strip's width against the middle ones' (which get 2 - this). */
private const val OUTER_BUTTON_WEIGHT = 1.12f
private const val INNER_BUTTON_WEIGHT = 2f - OUTER_BUTTON_WEIGHT

/** A button's share of the strip: wider outer buttons only where the screen's curve eats into them. */
private fun stripWeight(outer: Boolean, vertical: Boolean, curveInset: Dp): Float = when {
    vertical || curveInset == 0.dp -> 1f
    outer -> OUTER_BUTTON_WEIGHT
    else -> INNER_BUTTON_WEIGHT
}

/**
 * How far in from its outer side an outer button of [height] loses to an arc of [radius] ([ScreenCornerShape]) at half
 * its height, where the LED and name sit; 0 for square screen corners. The outer buttons get about that much more width
 * (from the middle ones, [stripWeight]) and keep their LED and name that far in, clear of the curve, which larger
 * system text sizes and narrower iPhones used to push the name into.
 */
private fun curveInset(radius: Dp, height: Dp): Dp {
    if (radius <= ButtonCorner) return 0.dp
    val r = maxOf(radius.value, height.value / 2)
    val dy = r - height.value / 2
    return (r - sqrt(maxOf(r * r - dy * dy, 0f))).dp
}

/**
 * The shape of card [slot]'s button in the bottom strip: card 1 and the last card follow the screen's rounded corner
 * with their outer side ([ScreenCornerShape]); the rest are plain.
 */
private fun stripShape(slot: Int, screenCorner: Dp): Shape {
    val outer = screenCorner - StripGap
    return when {
        outer <= ButtonCorner -> RoundedCornerShape(ButtonCorner)
        slot == 1 -> ScreenCornerShape(outer, mirrored = false)
        slot == IosCardHost.MAX_CARDS -> ScreenCornerShape(outer, mirrored = true)
        else -> RoundedCornerShape(ButtonCorner)
    }
}

/**
 * A button whose outer bottom corner is an arc of [radius]: the screen's corner radius less the strip's margin, so the
 * arc runs parallel to the screen's edge. The screen's corner is taller than the strip, so the arc can reach above the
 * button: its left side is then all curve, cut where it meets the top. A [RoundedCornerShape] cannot do that (it
 * shrinks corners that do not fit), and a smaller radius left the corner sticking out past the screen's curve. The
 * other corners get the usual small rounding. [mirrored] puts the arc on the right (the last card).
 */
private class ScreenCornerShape(private val radius: Dp, private val mirrored: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val r = with(density) { radius.toPx() }.coerceAtLeast(h / 2)
        val c = with(density) { ButtonCorner.toPx() }.coerceAtMost(h / 2)
        // The arc's circle, centred r in from the outer side and r up from the bottom (above the button if r > h).
        val cx = r
        val cy = h - r
        // Where the circle crosses the line y = c (just under the top corner).
        val dy = c - cy
        val xAtTop = cx - sqrt(maxOf(r * r - dy * dy, 0f))
        val topAngle = atan2(dy, xAtTop - cx) * RADIANS_TO_DEGREES

        // Built for the arc on the left; mirrored, every x is flipped and the arc's angles with it.
        fun x(value: Float) = if (mirrored) w - value else value
        fun angle(value: Float) = if (mirrored) 180f - value else value
        val path =
            Path().apply {
                moveTo(x(xAtTop), c)
                quadraticTo(x(xAtTop), 0f, x(xAtTop + c), 0f)
                lineTo(x(w - c), 0f)
                quadraticTo(x(w), 0f, x(w), c)
                lineTo(x(w), h - c)
                quadraticTo(x(w), h, x(w - c), h)
                lineTo(x(cx), h)
                arcTo(
                    rect = Rect(center = Offset(x(cx), cy), radius = r),
                    startAngleDegrees = angle(90f),
                    sweepAngleDegrees = if (mirrored) -(topAngle - 90f) else topAngle - 90f,
                    forceMoveTo = false,
                )
                close()
            }
        return Outline.Generic(path)
    }
}

private const val RADIANS_TO_DEGREES = 180f / PI.toFloat()

/**
 * The radius of the screen's rounded corners, in points (= dp in Compose on iOS); 0 on a screen with square corners.
 * UIKit has no public API for it (the private `_displayCornerRadius` would get the app rejected by App Review), so this
 * looks the model up by its native screen size in pixels. A model the table does not know yet still gets a typical
 * radius when it has a home indicator, and square corners otherwise.
 */
@OptIn(ExperimentalForeignApi::class)
private fun screenCornerRadius(): Dp {
    val screen = UIScreen.mainScreen
    val (width, height) = screen.nativeBounds.useContents { size.width.toInt() to size.height.toInt() }
    val portrait = minOf(width, height) to maxOf(width, height)
    KNOWN_CORNER_RADII[portrait]?.let {
        return it.dp
    }
    val window = UIApplication.sharedApplication.keyWindow
    val hasHomeIndicator = (window?.safeAreaInsets?.useContents { bottom } ?: 0.0) > 0.0
    return when {
        !hasHomeIndicator -> 0.dp
        UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad -> IPAD_CORNER_RADIUS.dp
        else -> IPHONE_CORNER_RADIUS.dp
    }
}

/** Corner radii in points by native screen size in pixels (portrait), for the iPhones with rounded corners. */
private val KNOWN_CORNER_RADII =
    mapOf(
        (1125 to 2436) to 39.0, // X, XS, 11 Pro
        (1242 to 2688) to 39.0, // XS Max, 11 Pro Max
        (828 to 1792) to 41.5, // XR, 11
        (1080 to 2340) to 44.0, // 12 mini, 13 mini
        (1170 to 2532) to 47.33, // 12, 12 Pro, 13, 13 Pro, 14, 16e
        (1284 to 2778) to 53.33, // 12 Pro Max, 13 Pro Max, 14 Plus
        (1179 to 2556) to 55.0, // 14 Pro, 15, 15 Pro, 16
        (1290 to 2796) to 55.0, // 14 Pro Max, 15 Plus, 15 Pro Max, 16 Plus
        (1206 to 2622) to 62.0, // 16 Pro, 17, 17 Pro
        (1260 to 2736) to 62.0, // Air
        (1320 to 2868) to 62.0, // 16 Pro Max, 17 Pro Max
    )

private const val IPHONE_CORNER_RADIUS = 47.33
private const val IPAD_CORNER_RADIUS = 18.0

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardButton(
    label: String,
    led: ConnectionState?,
    current: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
    onLongClickLabel: String?,
    onLongClick: (() -> Unit)?,
    vertical: Boolean,
    shape: Shape,
    curveStart: Dp,
    curveEnd: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val ledColor =
        when (led) {
            ConnectionState.Connected -> ConnectedColor
            ConnectionState.Connecting -> ConnectingColor
            null -> colors.outlineVariant
            else -> colors.outline
        }
    val labelText: @Composable () -> Unit = {
        Text(
            label,
            // The bottom strip is taller than Android's buttons, so its names can be a step larger.
            style = if (vertical) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (led == null) colors.onSurfaceVariant else colors.onSurface,
        )
    }
    Surface(
        shape = shape,
        color = if (current) colors.secondaryContainer else colors.surfaceContainerHighest,
        border = if (current) BorderStroke(CurrentBorderWidth, colors.primary) else null,
        modifier =
        modifier
            .alpha(if (locked) LOCKED_ALPHA else 1f)
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClickLabel = onLongClickLabel, onLongClick = onLongClick),
    ) {
        if (vertical) {
            // Rail: the LED above the name, like the rail's own icon-over-label items.
            Column(
                modifier = Modifier.padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Box(Modifier.size(LedSize).background(ledColor, CircleShape))
                labelText()
            }
        } else {
            Row(
                modifier = Modifier.fillMaxHeight().padding(start = 8.dp + curveStart, end = 8.dp + curveEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                Box(Modifier.size(LedSize).background(ledColor, CircleShape))
                labelText()
            }
        }
    }
}
