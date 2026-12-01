package com.example.tripchecker.data.folder

import android.content.Context
import androidx.core.content.edit
import com.example.tripchecker.sync.FolderSyncStore
import com.example.tripchecker.sync.IndexedEntry
import com.example.tripchecker.sync.Tombstones
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** [FolderSyncStore] in a private SharedPreferences file (excluded from Auto Backup by the backup rules). */
class PrefsFolderSyncStore(
    context: Context,
) : FolderSyncStore {
    private val prefs = context.getSharedPreferences("folder_sync", Context.MODE_PRIVATE)
    private val indexSerializer = MapSerializer(String.serializer(), IndexedEntry.serializer())

    override fun treeUri(): String? = prefs.getString(KEY_TREE, null)

    override fun setTreeUri(uri: String?) = prefs.edit { putString(KEY_TREE, uri) }

    override fun index(): Map<String, IndexedEntry> =
        prefs.getString(KEY_INDEX, null)
            ?.let { runCatching { Json.decodeFromString(indexSerializer, it) }.getOrNull() }
            .orEmpty()

    override fun setIndex(index: Map<String, IndexedEntry>) =
        prefs.edit { putString(KEY_INDEX, Json.encodeToString(indexSerializer, index)) }

    override fun tombstones(): Tombstones = read(KEY_DEAD_IDS, KEY_DEAD_SHAS)

    override fun setTombstones(tombstones: Tombstones) = write(KEY_DEAD_IDS, KEY_DEAD_SHAS, tombstones)

    override fun known(): Tombstones = read(KEY_KNOWN_IDS, KEY_KNOWN_SHAS)

    override fun setKnown(known: Tombstones) = write(KEY_KNOWN_IDS, KEY_KNOWN_SHAS, known)

    private fun read(idsKey: String, shasKey: String) =
        Tombstones(
            ids = prefs.getStringSet(idsKey, null).orEmpty().toSet(),
            shas = prefs.getStringSet(shasKey, null).orEmpty().toSet(),
        )

    private fun write(idsKey: String, shasKey: String, value: Tombstones) =
        prefs.edit {
            putStringSet(idsKey, value.ids)
            putStringSet(shasKey, value.shas)
        }

    private companion object {
        const val KEY_TREE = "tree_uri"
        const val KEY_INDEX = "scan_index"
        const val KEY_DEAD_IDS = "tombstone_ids"
        const val KEY_DEAD_SHAS = "tombstone_shas"
        const val KEY_KNOWN_IDS = "known_ids"
        const val KEY_KNOWN_SHAS = "known_shas"
    }
}
