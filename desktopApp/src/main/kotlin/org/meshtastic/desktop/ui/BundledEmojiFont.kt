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
package org.meshtastic.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import co.touchlab.kermit.Logger
import org.meshtastic.desktop.notification.DesktopOS

private const val EMOJI_FONT_PATH = "fonts/NotoColorEmoji.ttf"

/**
 * Noto Color Emoji (SIL OFL 1.1, license next to the font in resources), loaded once per process. Windows 10's Segoe UI
 * Emoji stops at Emoji 12 and has no flags, and a minimal Linux desktop may have no color emoji font at all, so newer
 * emoji such as 🦫 drew as empty boxes in messages and reactions.
 */
private val bundledEmojiFamily: FontFamily? by lazy {
    runCatching {
        val bytes =
            requireNotNull(Thread.currentThread().contextClassLoader?.getResourceAsStream(EMOJI_FONT_PATH)) {
                "Missing classpath resource: $EMOJI_FONT_PATH"
            }
                .use { it.readAllBytes() }
        FontFamily(Font("NotoColorEmoji", bytes))
    }
        .onFailure { Logger.w(it) { "Bundled emoji font not loaded; emoji fall back to system fonts" } }
        .getOrNull()
}

/**
 * Registers the bundled emoji font with this window's font resolver. A font Skia has registered is a fallback for every
 * character the requested family lacks, so all text in the window draws emoji from it without naming it anywhere.
 * Skipped on macOS, whose Apple Color Emoji is complete.
 */
@Composable
fun BundledEmojiFallback() {
    val resolver = LocalFontFamilyResolver.current
    remember(resolver) {
        if (DesktopOS.current() != DesktopOS.MacOS) {
            bundledEmojiFamily?.let { family -> runCatching { resolver.resolve(family) } }
        }
    }
}
