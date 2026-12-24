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
package org.meshtastic.app

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent

/**
 * apk-plus137: [MainActivity] of multi-node card 2, declared in the manifest in process `:slot2`, in the app's task.
 */
class MainActivitySlot2 : MainActivity()

/**
 * apk-plus137: [MainActivity] of multi-node card 3, declared in the manifest in process `:slot3`, in the app's task.
 */
class MainActivitySlot3 : MainActivity()

/**
 * apk-plus137: [MainActivity] of multi-node card 4, declared in the manifest in process `:slot4`, in the app's task.
 */
class MainActivitySlot4 : MainActivity()

/** The activity class of card [slot]. */
@Suppress("MagicNumber") // card numbers
fun activityClassForSlot(slot: Int): Class<out Activity> = when (slot) {
    2 -> MainActivitySlot2::class.java
    3 -> MainActivitySlot3::class.java
    4 -> MainActivitySlot4::class.java
    else -> MainActivity::class.java
}

/**
 * Brings card [slot] to the front of the app's single task, starting its process if it is not running yet. All cards
 * share one task (one window), so this reorders activities inside it, with no transition.
 */
fun Context.openSlot(slot: Int) {
    val flags =
        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
            Intent.FLAG_ACTIVITY_NO_ANIMATION or
            if (this is Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK
    startActivity(
        Intent(this, activityClassForSlot(slot)).addFlags(flags),
        ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle(),
    )
}
