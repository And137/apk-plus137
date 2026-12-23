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
package org.meshtastic.ios.ai

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Apple's on-device language frameworks (Translation, Foundation Models, NaturalLanguage), implemented in Swift by the
 * app (`AppleAi.swift`), since those APIs have no Objective-C face Kotlin could call. Everything runs on the phone;
 * nothing goes to a server. Callbacks may arrive on any thread.
 */
interface AppleAiBridge {
    /** Whether this iOS can translate without a SwiftUI view (iOS 26 and later). */
    fun translationSupported(): Boolean

    /**
     * Translates [text] into [targetTag] (a BCP 47 language tag). [sourceTag] null means detect it. [completion] gets a
     * code and a value: [TRANSLATED] with the text, [SAME_LANGUAGE], [NEEDS_DOWNLOAD] with the source tag, or
     * [UNAVAILABLE] with an optional reason.
     */
    fun translate(text: String, sourceTag: String?, targetTag: String, completion: (String, String?) -> Unit)

    /** Asks the user (Apple's sheet) to download the [sourceTag] to [targetTag] pair; null error means ready. */
    fun prepareLanguages(sourceTag: String, targetTag: String, completion: (String?) -> Unit)

    /** [MODEL_AVAILABLE], or why Apple's on-device model cannot answer (Apple Intelligence off, not ready, …). */
    fun modelAvailability(): String

    /**
     * Answers [prompt] with Apple's on-device model under [instructions]. [onPartial] gets the whole answer so far as
     * it grows; [completion] the final answer or an error. The returned task stops the generation.
     */
    @Suppress("LongParameterList")
    fun generate(
        instructions: String,
        prompt: String,
        temperature: Double,
        maxTokens: Int,
        onPartial: (String) -> Unit,
        completion: (String?, String?) -> Unit,
    ): AppleAiTask

    companion object {
        const val TRANSLATED = "translated"
        const val SAME_LANGUAGE = "same"
        const val NEEDS_DOWNLOAD = "download"
        const val UNAVAILABLE = "unavailable"
        const val MODEL_AVAILABLE = "available"
    }
}

/** A generation in progress. */
interface AppleAiTask {
    fun cancel()
}

/** The Swift side registers its bridge here at launch. Null until then, and on a build without it. */
internal object AppleAi {
    var bridge: AppleAiBridge? = null
}

/** Called by the app at launch with its Swift [AppleAiBridge]. */
fun registerAppleAi(bridge: AppleAiBridge) {
    AppleAi.bridge = bridge
}

/** A translation's outcome, as [AppleAiBridge.translate] reports it. */
internal data class AppleTranslation(val code: String, val value: String?)

internal suspend fun AppleAiBridge.translateText(text: String, sourceTag: String?, targetTag: String) =
    suspendCancellableCoroutine { continuation ->
        translate(text, sourceTag, targetTag) { code, value ->
            if (continuation.isActive) continuation.resume(AppleTranslation(code, value))
        }
    }

internal suspend fun AppleAiBridge.prepare(sourceTag: String, targetTag: String): String? =
    suspendCancellableCoroutine { continuation ->
        prepareLanguages(sourceTag, targetTag) { error -> if (continuation.isActive) continuation.resume(error) }
    }

/** A generation's progress: [Partial] snapshots, then one [Done] or [Failed]. */
internal sealed interface AppleGeneration {
    data class Partial(val text: String) : AppleGeneration

    data class Done(val text: String) : AppleGeneration

    data class Failed(val reason: String) : AppleGeneration
}

/** [AppleAiBridge.generate] as a flow; collecting it starts the generation, cancelling stops it. */
internal fun AppleAiBridge.generateFlow(
    instructions: String,
    prompt: String,
    temperature: Double,
    maxTokens: Int,
): Flow<AppleGeneration> = callbackFlow {
    val task =
        generate(
            instructions,
            prompt,
            temperature,
            maxTokens,
            onPartial = { trySend(AppleGeneration.Partial(it)) },
            completion = { text, error ->
                trySend(if (text != null) AppleGeneration.Done(text) else AppleGeneration.Failed(error ?: "unknown"))
                close()
            },
        )
    awaitClose { task.cancel() }
}
