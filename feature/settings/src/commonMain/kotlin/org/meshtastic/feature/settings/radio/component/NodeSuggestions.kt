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

import org.meshtastic.core.model.Node
import org.meshtastic.core.model.effectiveLongName

private const val NODE_ID_HEX_DIGITS = 8
private const val DEFAULT_SUGGESTION_COUNT = 5
private const val HEX_RADIX = 16
private const val PREFIX_MATCH = 0
private const val CONTAINS_MATCH = 1
private val labelledId = Regex("""\((![0-9a-fA-F]{1,8})\)\s*$""")
private val bareId = Regex("""^[0-9a-fA-F]{8}$""")

/** How a picked node is written in the field: its name with its id, which [resolveNodeInput] reads back. */
internal fun nodeInputText(nodeNum: Int, nodes: Map<Int, Node>): String {
    val id = formatNodeId(nodeNum)
    val name = nodes[nodeNum]?.effectiveLongName?.takeIf { it.isNotBlank() && it != id }
    return if (name == null) id else "$name ($id)"
}

/**
 * The node typed into a "node id or name" field: `!abcd1234` (or 8 bare hex digits), a picked suggestion (`Name
 * (!abcd1234)`), or a long or short name that exactly one known node has. Null when it names no node.
 */
internal fun resolveNodeInput(text: String, nodes: Map<Int, Node>): Int? {
    val input = text.trim()
    val typedId =
        labelledId.find(input)?.groupValues?.get(1) ?: input.takeIf { it.startsWith("!") || bareId.matches(it) }
    return when {
        input.isEmpty() -> null

        typedId != null -> parseNodeId(typedId)?.takeIf { it != 0 }

        else ->
            // Null for no match and for several: a name two nodes share is not an answer.
            nodes.values
                .singleOrNull {
                    it.effectiveLongName.equals(input, ignoreCase = true) ||
                        it.user.long_name.equals(input, ignoreCase = true) ||
                        it.user.short_name.equals(input, ignoreCase = true)
                }
                ?.num
    }
}

/** A node's name with its id for lists, or the id alone when the app knows no name. */
internal fun listNodeLabel(nodeNum: Int, nodes: Map<Int, Node>): String {
    val id = formatNodeId(nodeNum)
    val name = nodes[nodeNum]?.effectiveLongName
    return if (name.isNullOrBlank() || name == id) id else "$name ($id)"
}

/**
 * Known nodes matching what is typed so far, for the list under the field: names or ids containing [text], those
 * starting with it first, then the most recently heard. Empty when nothing is typed or [text] holds a picked node.
 */
internal fun nodeSuggestions(
    text: String,
    nodes: Map<Int, Node>,
    exclude: Set<Int> = emptySet(),
    limit: Int = DEFAULT_SUGGESTION_COUNT,
): List<Node> {
    val query = text.trim().removePrefix("!").lowercase()
    if (query.isEmpty() || labelledId.containsMatchIn(text.trim())) return emptyList()
    fun keys(node: Node) = listOf(
        node.effectiveLongName.lowercase(),
        node.user.long_name.lowercase(),
        node.user.short_name.lowercase(),
        node.num.toUInt().toString(HEX_RADIX).padStart(NODE_ID_HEX_DIGITS, '0'),
    )
    return nodes.values
        .asSequence()
        .filter { it.num !in exclude }
        .mapNotNull { node ->
            val keys = keys(node)
            when {
                keys.any { it.startsWith(query) } -> node to PREFIX_MATCH
                keys.any { it.contains(query) } -> node to CONTAINS_MATCH
                else -> null
            }
        }
        .sortedWith(compareBy<Pair<Node, Int>> { it.second }.thenByDescending { it.first.lastHeard })
        .take(limit)
        .map { it.first }
        .toList()
}
