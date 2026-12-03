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
package org.meshtastic.core.common

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File

/**
 * apk-plus137 multi-node cards: every card ("slot") is its own process running a full copy of the app with one radio
 * connection. Slot 1 is the normal app process and keeps every existing file path; slot N (2..[MAX_SLOTS]) runs in
 * process `<package>:slotN` and keeps its node databases and per-connection stores under [slotRoot], so two cards never
 * write the same session file. Stores that hold app-wide settings (theme, language, filters) stay shared.
 */
object SlotContext {
    /** How many cards the manifest declares (slot processes and their activity/service copies). */
    const val MAX_SLOTS = 3

    private const val PROCESS_SUFFIX = ":slot"

    /** This process's slot: 1 for the main process, N for `<package>:slotN`. */
    val slot: Int by lazy {
        if (ContextServices.isAppSet) slotOfProcess(currentProcessName(ContextServices.app)) else 1
    }

    /** True in the main process (slot 1), which alone runs app-wide jobs such as WorkManager and widgets. */
    val isMainSlot: Boolean
        get() = slot == 1

    /** Parses a process name into its slot; anything that is not `…:slotN` with N in range is slot 1. */
    fun slotOfProcess(processName: String?): Int {
        val index = processName?.substringAfterLast(PROCESS_SUFFIX, "")?.toIntOrNull() ?: return 1
        return if (processName.contains(PROCESS_SUFFIX) && index in 2..MAX_SLOTS) index else 1
    }

    /** Root of slot [slot]'s own files; null for slot 1, whose files stay where they always were. */
    fun slotRoot(context: Context, slot: Int = this.slot): File? =
        if (slot == 1) null else File(context.filesDir, "slots/slot$slot")

    /**
     * Where this slot's DataStore file [fileName] lives: the usual `datastore/` for slot 1, its own folder otherwise.
     */
    fun dataStoreFile(context: Context, fileName: String): File {
        val root = slotRoot(context) ?: return File(context.filesDir, "datastore/$fileName")
        return File(root, "datastore/$fileName").also { it.parentFile?.mkdirs() }
    }

    /** Where this slot's database [dbName] lives: the app's databases folder for slot 1, its own folder otherwise. */
    fun databaseFile(context: Context, dbName: String): File {
        val root = slotRoot(context) ?: return context.getDatabasePath(dbName)
        return File(root, "databases/$dbName").also { it.parentFile?.mkdirs() }
    }

    /** Tag prefix that keeps this slot's notifications apart from the other cards' (empty for slot 1). */
    val notificationTagPrefix: String
        get() = if (slot == 1) "" else "slot$slot:"

    private fun currentProcessName(app: Application): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Application.getProcessName()
    } else {
        val pid = Process.myPid()
        (app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.runningAppProcesses
            ?.firstOrNull { it.pid == pid }
            ?.processName
    }
}
