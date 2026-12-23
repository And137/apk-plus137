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
package org.meshtastic.feature.settings.radio.component

import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.get
import kotlinx.cinterop.set
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPlayerNode
import platform.AVFAudio.AVAudioPlayerNodeCompletionDataPlayedBack
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

private const val SAMPLE_RATE = 44_100.0
private const val AMPLITUDE = 0.3f
private const val FADE_MS = 5
private const val MAX_TUNE_MS = 30_000
private const val MS_PER_SECOND = 1000

/**
 * Plays an RTTTL tune as plain sine tones, the way a radio's buzzer would sound it, so the ringtone can be checked
 * before it is saved. A new tune stops the one playing; [playing] tells the screen whether to offer play or stop.
 */
@OptIn(ExperimentalForeignApi::class)
internal object RtttlPlayer {
    private var engine: AVAudioEngine? = null
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    fun play(rtttl: String) {
        stop()
        val notes = parseRtttl(rtttl)
        if (notes.isEmpty()) return
        val format = AVAudioFormat(standardFormatWithSampleRate = SAMPLE_RATE, channels = 1u)
        val buffer = render(notes, format) ?: return
        runCatching {
            AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryPlayback, error = null)
            AVAudioSession.sharedInstance().setActive(true, error = null)
            val audio = AVAudioEngine()
            val player = AVAudioPlayerNode()
            audio.attachNode(player)
            audio.connect(player, to = audio.mainMixerNode, format = format)
            audio.startAndReturnError(null)
            engine = audio
            // Called on an audio thread once the last sample has been heard. Only the tune that is still current
            // may reset the state, so a finished old tune does not stop a new one.
            player.scheduleBuffer(
                buffer,
                completionCallbackType = AVAudioPlayerNodeCompletionDataPlayedBack,
            ) { _ ->
                dispatch_async(dispatch_get_main_queue()) { if (engine === audio) stop() }
            }
            player.play()
            _playing.value = true
        }
            .onFailure {
                Logger.e(it) { "Failed to play ringtone" }
                stop()
            }
    }

    fun stop() {
        val audio = engine
        engine = null
        _playing.value = false
        audio?.stop()
        runCatching { AVAudioSession.sharedInstance().setActive(false, error = null) }
    }

    private fun render(notes: List<RtttlNote>, format: AVAudioFormat): AVAudioPCMBuffer? {
        val totalMs = min(notes.sumOf { it.durationMs }, MAX_TUNE_MS)
        val frames = (totalMs.toLong() * SAMPLE_RATE.toLong() / MS_PER_SECOND).toInt()
        val buffer = AVAudioPCMBuffer(pCMFormat = format, frameCapacity = frames.coerceAtLeast(0).toUInt())
        buffer.frameLength = frames.coerceAtLeast(0).toUInt()
        val samples = buffer.floatChannelData?.get(0)?.takeIf { frames > 0 } ?: return null
        val fadeFrames = (SAMPLE_RATE * FADE_MS / MS_PER_SECOND).toInt()
        var start = 0
        for (note in notes) {
            val length = (note.durationMs.toLong() * SAMPLE_RATE.toLong() / MS_PER_SECOND).toInt()
            val end = min(start + length, frames)
            val step = 2 * PI * note.frequencyHz / SAMPLE_RATE
            for (i in start until end) {
                val n = i - start
                // A short fade at both ends keeps the notes from clicking.
                val envelope = min(1f, min(n, end - 1 - i).toFloat() / fadeFrames)
                samples[i] = if (note.frequencyHz > 0) AMPLITUDE * envelope * sin(step * n).toFloat() else 0f
            }
            start = end
            if (start >= frames) break
        }
        return buffer
    }
}
