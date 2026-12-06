package com.myplayer.app

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject

data class AudioTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val duration: Long,
    val contentUri: Uri,
    val albumArtUri: Uri
)

class MusicRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("mono_player_prefs", Context.MODE_PRIVATE)

    fun loadLocalTracks(): List<AudioTrack> {
        val tracks = mutableListOf<AudioTrack>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 15000"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            null,
            sortOrder
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val albumId = cursor.getLong(albumIdCol)
                val rawArtist = cursor.getString(artistCol)
                tracks.add(
                    AudioTrack(
                        id = id,
                        title = cursor.getString(titleCol) ?: "Без названия",
                        artist = if (rawArtist.isNullOrBlank() || rawArtist == "<unknown>") "Неизвестный исполнитель" else rawArtist,
                        album = cursor.getString(albumCol) ?: "",
                        duration = cursor.getLong(durationCol),
                        contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id),
                        albumArtUri = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)
                    )
                )
            }
        }
        return tracks
    }

    fun getFavorites(): Set<Long> {
        val raw = prefs.getStringSet("favorites", emptySet()) ?: emptySet()
        return raw.mapNotNull { it.toLongOrNull() }.toSet()
    }

    fun toggleFavorite(trackId: Long): Set<Long> {
        val current = getFavorites().toMutableSet()
        if (!current.add(trackId)) current.remove(trackId)
        prefs.edit().putStringSet("favorites", current.map { it.toString() }.toSet()).apply()
        return current
    }

    fun getPlaylists(): Map<String, List<Long>> {
        val jsonStr = prefs.getString("playlists", "{}") ?: "{}"
        val obj = JSONObject(jsonStr)
        val result = linkedMapOf<String, List<Long>>()
        obj.keys().forEach { name ->
            val arr = obj.getJSONArray(name)
            val ids = mutableListOf<Long>()
            for (i in 0 until arr.length()) ids.add(arr.getLong(i))
            result[name] = ids
        }
        return result
    }

    fun savePlaylists(playlists: Map<String, List<Long>>) {
        val obj = JSONObject()
        playlists.forEach { (name, ids) ->
            val arr = JSONArray()
            ids.forEach { arr.put(it) }
            obj.put(name, arr)
        }
        prefs.edit().putString("playlists", obj.toString()).apply()
    }
}
