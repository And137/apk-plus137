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
package org.meshtastic.feature.settings.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.cancel
import org.meshtastic.core.resources.fwplus_version_query_message
import org.meshtastic.core.resources.fwplus_version_query_no_response
import org.meshtastic.core.resources.fwplus_version_query_title
import org.meshtastic.core.resources.fwplus_version_query_waiting
import org.meshtastic.core.resources.okay
import org.meshtastic.core.resources.send
import org.meshtastic.core.ui.component.MeshtasticDialog

/**
 * Remote administration of a node whose firmware is unknown to be FW+: offers to ask it for its FW+ version, so that
 * the FW+ settings appear. Nothing is shown for the local node or for a node already known to run FW+.
 */
@Composable
fun FwPlusVersionPrompt(destNum: Int?, isLocal: Boolean) {
    if (destNum == null || isLocal) return
    val probe =
        koinViewModel<FwPlusVersionProbeViewModel>(key = "fwPlusVersionProbe-$destNum") { parametersOf(destNum) }
    val shouldAsk by probe.shouldAsk.collectAsStateWithLifecycle()
    val noResponse by probe.noResponse.collectAsStateWithLifecycle()
    val remainingSeconds by probe.remainingSeconds.collectAsStateWithLifecycle()
    if (shouldAsk) {
        MeshtasticDialog(
            title = stringResource(Res.string.fwplus_version_query_title),
            message = stringResource(Res.string.fwplus_version_query_message),
            confirmText = stringResource(Res.string.send),
            onConfirm = probe::ask,
            dismissText = stringResource(Res.string.cancel),
            onDismiss = probe::decline,
        )
    }
    remainingSeconds?.let { seconds ->
        MeshtasticDialog(
            title = stringResource(Res.string.fwplus_version_query_title),
            message = stringResource(Res.string.fwplus_version_query_waiting, seconds),
            dismissText = stringResource(Res.string.cancel),
            onDismiss = probe::cancelWaiting,
        )
    }
    if (noResponse) {
        MeshtasticDialog(
            title = stringResource(Res.string.fwplus_version_query_title),
            message = stringResource(Res.string.fwplus_version_query_no_response),
            confirmText = stringResource(Res.string.okay),
            onConfirm = probe::dismissNoResponse,
            onDismiss = probe::dismissNoResponse,
        )
    }
}
