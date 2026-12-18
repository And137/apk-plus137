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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.model.Node
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.fwplus_backup_check
import org.meshtastic.core.resources.fwplus_backup_check_summary
import org.meshtastic.core.resources.fwplus_bkt_main
import org.meshtastic.core.resources.fwplus_bkt_no_route
import org.meshtastic.core.resources.fwplus_bkt_saved
import org.meshtastic.core.resources.fwplus_bkt_silent
import org.meshtastic.core.resources.fwplus_mrt_button
import org.meshtastic.core.resources.fwplus_mrt_cooldown
import org.meshtastic.core.resources.fwplus_mrt_no_answer
import org.meshtastic.core.resources.fwplus_mrt_no_entry
import org.meshtastic.core.resources.fwplus_mrt_other
import org.meshtastic.core.resources.fwplus_mrt_progress
import org.meshtastic.core.resources.fwplus_mrt_refused
import org.meshtastic.core.resources.fwplus_mrt_remove
import org.meshtastic.core.resources.fwplus_mrt_replace
import org.meshtastic.core.resources.fwplus_mrt_silent
import org.meshtastic.core.resources.fwplus_mrt_summary
import org.meshtastic.core.resources.fwplus_mrt_waiting
import org.meshtastic.core.resources.fwplus_mrt_works
import org.meshtastic.core.ui.component.TitledCard
import org.meshtastic.fwplus.proto.ManualRoutesConfig

/**
 * The permanent entries of [config] with what the test of [kind] found for each: of the manual hop or of the backup hop
 * (the same card, buttons and progress; only the texts differ). A manual entry whose hop did not work can be replaced
 * ([onReplace]): the entry goes from the list, which is saved at once, and the node keeps the hop that worked (or the
 * one it learned) as an ordinary next hop.
 */
@Suppress("LongMethod")
@Composable
internal fun ManualRouteTestCard(
    kind: RouteTestKind,
    state: ManualRouteTestState,
    config: ManualRoutesConfig,
    nodes: Map<Int, Node>,
    enabled: Boolean,
    cooldownSecondsLeft: Long,
    onStart: (List<Int>) -> Unit,
    onReplace: (Int) -> Unit,
) {
    val permanent = config.routes.filter { it.permanent }
    if (permanent.isEmpty()) return
    val title =
        stringResource(
            if (kind == RouteTestKind.MANUAL) Res.string.fwplus_mrt_button else Res.string.fwplus_backup_check,
        )
    TitledCard(title = title) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(
                    if (kind == RouteTestKind.MANUAL) {
                        Res.string.fwplus_mrt_summary
                    } else {
                        Res.string.fwplus_backup_check_summary
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { onStart(permanent.map { it.dest }) },
                enabled = enabled && !state.running && state.pending.isEmpty() && cooldownSecondsLeft == 0L,
            ) {
                Text(title)
            }
            CooldownLine(cooldownSecondsLeft)
            if (state.total > 0 && (state.running || state.pending.isNotEmpty())) {
                Text(
                    stringResource(Res.string.fwplus_mrt_progress, state.sent, state.total),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (state.refused) ErrorLine(stringResource(Res.string.fwplus_mrt_refused))
            if (state.noAnswer) {
                ErrorLine(
                    stringResource(
                        Res.string.fwplus_mrt_no_answer,
                        if (kind == RouteTestKind.MANUAL) "13723" else "13724",
                    ),
                )
            }
        }
        permanent.forEach { route ->
            val result = state.results[route.dest]
            val waiting = result == null && route.dest in state.pending
            if (result == null && !waiting) return@forEach
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(nodeLabel(route.dest, nodes), style = MaterialTheme.typography.bodyLarge)
                if (waiting) {
                    Text(stringResource(Res.string.fwplus_mrt_waiting), style = MaterialTheme.typography.bodyMedium)
                }
                if (result != null) {
                    Text(
                        resultText(kind, result, nodes),
                        style = MaterialTheme.typography.bodyMedium,
                        color =
                        if (result.outcome == ManualRouteTestOutcome.WORKS) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    // Only a manual entry can be replaced; a backup test just reports.
                    when (result.outcome.takeIf { kind == RouteTestKind.MANUAL }) {
                        ManualRouteTestOutcome.OTHER_HOP ->
                            Button(onClick = { onReplace(route.dest) }, enabled = enabled) {
                                Text(stringResource(Res.string.fwplus_mrt_replace))
                            }

                        ManualRouteTestOutcome.NO_REPLY ->
                            OutlinedButton(onClick = { onReplace(route.dest) }, enabled = enabled) {
                                Text(stringResource(Res.string.fwplus_mrt_remove))
                            }

                        else -> Unit
                    }
                }
            }
        }
    }
}

/** The wait before the next check may start (10 minutes after the last one), shown under its button. */
@Composable
internal fun CooldownLine(secondsLeft: Long) {
    if (secondsLeft <= 0L) return
    Text(
        stringResource(Res.string.fwplus_mrt_cooldown, formatCooldown(secondsLeft)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ErrorLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun resultText(kind: RouteTestKind, result: ManualRouteTestResult, nodes: Map<Int, Node>): String {
    val hop = nodeLabel(result.altHop, nodes)
    return when (kind) {
        RouteTestKind.MANUAL ->
            when (result.outcome) {
                ManualRouteTestOutcome.WORKS -> stringResource(Res.string.fwplus_mrt_works)
                ManualRouteTestOutcome.OTHER_HOP -> stringResource(Res.string.fwplus_mrt_other, hop)
                ManualRouteTestOutcome.NO_REPLY -> stringResource(Res.string.fwplus_mrt_silent)
                ManualRouteTestOutcome.NO_ENTRY -> stringResource(Res.string.fwplus_mrt_no_entry)
            }

        RouteTestKind.BACKUP ->
            when (result.outcome) {
                ManualRouteTestOutcome.WORKS -> stringResource(Res.string.fwplus_bkt_main)
                ManualRouteTestOutcome.OTHER_HOP -> stringResource(Res.string.fwplus_bkt_saved, hop)
                ManualRouteTestOutcome.NO_REPLY -> stringResource(Res.string.fwplus_bkt_silent)
                ManualRouteTestOutcome.NO_ENTRY -> stringResource(Res.string.fwplus_bkt_no_route)
            }
    }
}
