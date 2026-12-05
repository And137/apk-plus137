/*
 * Copyright (c) 2026 Meshtastic LLC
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
@file:Suppress("TooManyFunctions", "LoopWithTooManyJumpStatements")

package org.meshtastic.core.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import co.touchlab.kermit.Logger
import org.jetbrains.compose.resources.StringResource
import org.koin.compose.koinInject
import org.meshtastic.core.resources.getStringSuspend
import platform.Foundation.NSCharacterSet
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.URLQueryAllowedCharacterSet
import platform.Foundation.stringByAddingPercentEncodingWithAllowedCharacters
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIScreen
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.popoverPresentationController

// region Clipboard and text

// UIPasteboard has no "sensitive" flag for a plain string item, so it is accepted and ignored, as on desktop.
@OptIn(ExperimentalComposeUiApi::class)
actual fun createClipEntry(text: String, label: String, sensitive: Boolean): ClipEntry = ClipEntry.withPlainText(text)

@OptIn(ExperimentalComposeUiApi::class)
actual fun ClipEntry.plainText(): String? = getPlainText()

/**
 * Compose's `fromHtml` is not available here, so this covers what the app's strings use: links, bold, italic, line and
 * paragraph breaks, and the common entities. Other tags are dropped and their text kept.
 */
actual fun annotatedStringFromHtml(html: String, linkStyles: TextLinkStyles?): AnnotatedString = buildAnnotatedString {
    var index = 0
    while (index < html.length) {
        val tagStart = html.indexOf('<', index)
        val textEnd = if (tagStart < 0) html.length else tagStart
        append(decodeHtmlEntities(html.substring(index, textEnd)))
        if (tagStart < 0) break
        val tagEnd = html.indexOf('>', tagStart)
        if (tagEnd < 0) {
            append(decodeHtmlEntities(html.substring(tagStart)))
            break
        }
        applyHtmlTag(html.substring(tagStart + 1, tagEnd).trim(), linkStyles)
        index = tagEnd + 1
    }
}

private fun AnnotatedString.Builder.applyHtmlTag(tag: String, linkStyles: TextLinkStyles?) {
    val closing = tag.startsWith("/")
    val name = tag.removePrefix("/").takeWhile { it.isLetterOrDigit() }.lowercase()
    when (name) {
        "br" -> append('\n')

        "p" -> if (closing) append("\n\n")

        "b",
        "strong",
        -> if (closing) safePop() else pushStyle(SpanStyle(fontWeight = FontWeight.Bold))

        "i",
        "em",
        -> if (closing) safePop() else pushStyle(SpanStyle(fontStyle = FontStyle.Italic))

        "a" ->
            if (closing) {
                safePop()
            } else {
                val href = HREF_PATTERN.find(tag)?.groupValues?.get(1).orEmpty()
                pushLink(LinkAnnotation.Url(decodeHtmlEntities(href), linkStyles))
            }
    }
}

// A stray closing tag must not crash the dialog that shows the string.
private fun AnnotatedString.Builder.safePop() {
    runCatching { pop() }
}

private val HREF_PATTERN = Regex("href\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)

private fun decodeHtmlEntities(text: String): String = text
    .replace("&nbsp;", "\u00A0")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&apos;", "'")
    .replace("&amp;", "&")

// endregion

// region Toasts

/** iOS has no toast, so the message goes to the shared snackbar host. */
@Composable
actual fun rememberShowToast(): suspend (String) -> Unit {
    val snackbarManager = koinInject<SnackbarManager>()
    return { message -> snackbarManager.showSnackbar(message) }
}

@Composable
actual fun rememberShowToastResource(): suspend (StringResource) -> Unit {
    val snackbarManager = koinInject<SnackbarManager>()
    return { resource -> snackbarManager.showSnackbar(getStringSuspend(resource)) }
}

// endregion

// region Opening other apps

@Composable actual fun rememberOpenUrl(): (url: String) -> Unit = { url -> openUrl(url) }

/** Opens Apple Maps with a pin at the coordinates, labelled [label]. */
@Composable
actual fun rememberOpenMap(): (latitude: Double, longitude: Double, label: String) -> Unit =
    { latitude, longitude, label ->
        openUrl("https://maps.apple.com/?ll=$latitude,$longitude&q=${label.percentEncoded()}")
    }

@Composable
actual fun rememberShareText(): (text: String, subject: String) -> Unit = { text, _ ->
    // The subject has no place in a plain-text share sheet; mail-like targets take the first line of the text.
    val sheet = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
    // On iPad the sheet is a popover and needs an anchor, or UIKit throws.
    topViewController()?.let { presenter ->
        sheet.popoverPresentationController?.sourceView = presenter.view
        presenter.presentViewController(sheet, animated = true, completion = null)
    }
}

// iOS only opens the app's own page in Settings; the Bluetooth, location and Wi-Fi switches are not reachable directly.
@Composable actual fun rememberOpenAppSettings(): () -> Unit = { openUrl(UIApplicationOpenSettingsURLString) }

@Composable actual fun rememberOpenLocationSettings(): () -> Unit = rememberOpenAppSettings()

@Composable actual fun rememberOpenBluetoothSettings(): () -> Unit = rememberOpenAppSettings()

@Composable actual fun rememberOpenWifiSettings(): () -> Unit = rememberOpenAppSettings()

// iPhones expose no NFC settings page.
@Composable actual fun rememberOpenNfcSettings(): () -> Unit = {}

// endregion

// region Screen

@Composable
actual fun KeepScreenOn(enabled: Boolean) {
    DisposableEffect(enabled) {
        UIApplication.sharedApplication.idleTimerDisabled = enabled
        onDispose { if (enabled) UIApplication.sharedApplication.idleTimerDisabled = false }
    }
}

@Composable
actual fun SetScreenBrightness(brightness: Float) {
    DisposableEffect(brightness) {
        val screen = UIScreen.mainScreen
        val previous = screen.brightness
        screen.brightness = brightness.coerceIn(0f, 1f).toDouble()
        onDispose { screen.brightness = previous }
    }
}

// endregion

private fun openUrl(url: String) {
    val nsUrl = NSURL.URLWithString(url)
    if (nsUrl == null) {
        Logger.w { "Not a valid URL: $url" }
        return
    }
    UIApplication.sharedApplication.openURL(nsUrl, options = emptyMap<Any?, Any>(), completionHandler = null)
}

@Suppress("CAST_NEVER_SUCCEEDS")
private fun String.percentEncoded(): String =
    (this as NSString).stringByAddingPercentEncodingWithAllowedCharacters(NSCharacterSet.URLQueryAllowedCharacterSet)
        ?: this

/** The view controller currently on top, to present system sheets from. */
internal fun topViewController(): UIViewController? {
    val window =
        UIApplication.sharedApplication.connectedScenes
            .filterIsInstance<UIWindowScene>()
            .flatMap { scene -> scene.windows.filterIsInstance<UIWindow>() }
            .firstOrNull { it.isKeyWindow() }
    var controller = window?.rootViewController
    while (controller?.presentedViewController != null) controller = controller.presentedViewController
    return controller
}
