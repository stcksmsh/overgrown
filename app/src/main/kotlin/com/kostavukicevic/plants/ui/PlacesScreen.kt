// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.voicedResource

@Composable
fun PlacesScreen(undo: UndoDelete, onBack: () -> Unit, onEdit: (Long) -> Unit, onAdd: () -> Unit) {
    val g = rememberGraph()
    val places by g.garden.places.collectAsState(null)
    val plants by g.garden.plants.collectAsState(null)
    val tick = changeTick()
    val users by produceState<Map<Long, List<PlantEntity>>?>(null, plants, tick) { value = plants?.let { g.garden.placeUsers() } }
    val deleted = stringResource(R.string.deleted)
    val inUse = stringResource(R.string.place_in_use)
    val undoLabel = stringResource(R.string.undo)
    val failed = stringResource(R.string.delete_failed)
    val res = LocalResources.current

    ListPage(
        title = stringResource(R.string.places_title),
        onBack = onBack,
        addLabel = stringResource(R.string.add_place),
        onAdd = onAdd,
        empty = voicedResource(R.string.places_empty),
        undo = undo,
        // Shown once their plants are known too, so a delete tap never lands before the in-use check can run.
        items = places?.takeIf { users != null }?.map { p ->
            val key = "place:${p.id}"
            ListItem(
                key = key,
                title = p.name,
                subtitle = null,
                onOpen = null,
                onEdit = { onEdit(p.id) },
                onDelete = onDelete@{
                    // Deleting a place deletes its plants with it, so a place in use is never deleted from here.
                    // Plants waiting on their own Undo still count: they still exist.
                    val there = users?.get(p.id)
                    if (there != null) {
                        undo.say(inUse.format(p.name, Texts.joined(res, there.map { it.name })))
                        return@onDelete
                    }
                    undo.delete(key, deleted.format(p.name), undoLabel, failed.format(p.name)) {
                        g.outlive {
                            // A plant may have been put here while the snackbar was showing.
                            if (!g.garden.deletePlace(p.id)) undo.hidden -= key
                            g.changed()
                        }
                    }
                },
            )
        },
    )
}
