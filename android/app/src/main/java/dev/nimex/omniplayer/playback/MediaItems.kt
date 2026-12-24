package dev.nimex.omniplayer.playback

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import dev.nimex.omniplayer.api.PlaybackState
import dev.nimex.omniplayer.api.Track
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private const val EXTRA_TRACK = "dev.nimex.omniplayer.track"
private val itemJson = Json { ignoreUnknownKeys = true; explicitNulls = false }

/** `MediaItem` de una canción: `mediaId` = id de la canción, con sus metadatos y la `Track` entera en los extras. */
fun Track.toMediaItem(uri: Uri, coverUri: Uri): MediaItem =
    MediaItem.Builder().setMediaId(id).setUri(uri).setMediaMetadata(metadata(coverUri)).build()

/**
 * `MediaItem` sin URI para mandarlo desde la interfaz por el `MediaController`: el servicio lo completa con el
 * archivo descargado o el servidor (`onAddMediaItems`). La portada la pone también el servicio.
 */
fun Track.toRequestItem(): MediaItem =
    MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata(null)).build()

@OptIn(UnstableApi::class)
private fun Track.metadata(coverUri: Uri?): MediaMetadata {
    val extras = Bundle().apply { putString(EXTRA_TRACK, itemJson.encodeToString(Track.serializer(), this@metadata)) }
    return MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setAlbumTitle(album)
        .setTrackNumber(trackNo)
        .setDiscNumber(discNo)
        .setDurationMs(durationMs)
        .setArtworkUri(if (hasCover) coverUri else null)
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setExtras(extras)
        .build()
}

/** La `Track` que lleva un `MediaItem` creado con [toMediaItem] (null si viene de otro sitio). */
fun MediaItem.track(): Track? {
    val raw = mediaMetadata.extras?.getString(EXTRA_TRACK) ?: return null
    return try {
        itemJson.decodeFromString(Track.serializer(), raw)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** Canciones de un `PlaybackState` leído (servidor o local), en el orden de la cola. */
suspend fun PlaybackState.toMediaItems(source: TrackSource, cover: (String) -> Uri): List<MediaItem> =
    tracks.orEmpty().map { it.toMediaItem(source.uriFor(it.id), cover(it.id)) }

/** Canción del orden de reproducción en la que hay que empezar. */
fun PlaybackState.startIndex(): Int = order.getOrNull(index) ?: 0

internal fun repeatToPlayer(repeat: String) = when (repeat) {
    "all" -> Player.REPEAT_MODE_ALL
    "one" -> Player.REPEAT_MODE_ONE
    else -> Player.REPEAT_MODE_OFF
}

private fun repeatFromPlayer(mode: Int) = when (mode) {
    Player.REPEAT_MODE_ALL -> "all"
    Player.REPEAT_MODE_ONE -> "one"
    else -> "off"
}

/**
 * Pone la cola en el reproductor, en pausa (no toca `playWhenReady`). Si es un `ExoPlayer`, conserva el orden
 * aleatorio guardado; en otro `Player` (p. ej. un `MediaController`) el orden aleatorio se rehace.
 */
@OptIn(UnstableApi::class)
fun Player.restore(state: PlaybackState, items: List<MediaItem>) {
    if (items.isEmpty()) return
    setMediaItems(items, state.startIndex().coerceIn(0, items.lastIndex), state.positionMs)
    repeatMode = repeatToPlayer(state.repeat)
    if (this is ExoPlayer && state.shuffle && state.order.size == items.size) {
        setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(state.order.toIntArray(), System.nanoTime()))
    }
    shuffleModeEnabled = state.shuffle
    prepare()
}

/** Foto de lo que hay en el reproductor para `PlaybackSync.save` (null si la cola está vacía). */
fun Player.snapshot(device: String): PlaybackState? {
    val count = mediaItemCount
    if (count == 0) return null
    val tracks = ArrayList<Track>(count)
    for (i in 0 until count) tracks += getMediaItemAt(i).track() ?: return null
    val order = ArrayList<Int>(count)
    val timeline = currentTimeline
    if (shuffleModeEnabled && timeline.windowCount == count) {
        var w = timeline.getFirstWindowIndex(true)
        while (w != androidx.media3.common.C.INDEX_UNSET && order.size < count) {
            order += w
            w = timeline.getNextWindowIndex(w, Player.REPEAT_MODE_OFF, true)
        }
    }
    if (order.size != count) {
        order.clear()
        for (i in 0 until count) order += i
    }
    val index = order.indexOf(currentMediaItemIndex).coerceAtLeast(0)
    return PlaybackState(
        trackIds = tracks.map { it.id },
        tracks = tracks,
        order = order,
        index = index,
        positionMs = currentPosition.coerceAtLeast(0),
        shuffle = shuffleModeEnabled && order.size == count,
        repeat = repeatFromPlayer(repeatMode),
        device = device.take(80),
    )
}
