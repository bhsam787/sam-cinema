package com.sam.cinema.ui

import android.content.Context
import android.widget.Toast
import com.sam.cinema.data.Entry
import com.sam.cinema.data.H5ai
import com.sam.cinema.data.Progress
import com.sam.cinema.data.Titles
import com.sam.cinema.player.PlayerActivity

/** Helpers that turn folders into playlists and open the player. */
object Playback {
    fun videos(items: List<Entry>): List<Entry> =
        items.filter { it.isVideo }.sortedWith(compareBy(Titles.natural) { it.name })

    /** The movie file in a movie folder: biggest video that isn't a sample/trailer. */
    fun mainVideo(items: List<Entry>): Entry? {
        val v = items.filter { it.isVideo }
        return v.filterNot { it.name.contains("sample", true) || it.name.contains("trailer", true) }
            .maxByOrNull { it.size } ?: v.maxByOrNull { it.size }
    }

    fun play(
        ctx: Context,
        playlist: List<Entry>,
        index: Int,
        title: String,
        detailUrl: String,
        fromStart: Boolean = false,
        folderItems: List<Entry> = emptyList(),
    ) {
        if (playlist.isEmpty()) {
            Toast.makeText(ctx, "No video found in this folder", Toast.LENGTH_SHORT).show(); return
        }
        PlayerActivity.start(
            ctx,
            urls = playlist.map { it.url },
            names = playlist.map { it.name },
            index = index.coerceIn(0, playlist.lastIndex),
            title = title,
            detailUrl = detailUrl,
            fromStart = fromStart,
            serverSubs = folderItems.filter { it.isSubtitle }.map { it.url },
        )
    }

    /** Resume something from "Continue watching". */
    suspend fun resume(ctx: Context, p: Progress, fromStart: Boolean = false) {
        val items = runCatching { H5ai.list(p.folderUrl) }.getOrElse {
            Toast.makeText(ctx, "Server not reachable", Toast.LENGTH_SHORT).show(); return
        }
        val list = videos(items)
        val idx = list.indexOfFirst { it.url == p.videoUrl }
        if (idx < 0) {
            Toast.makeText(ctx, "This file was moved on the server", Toast.LENGTH_SHORT).show(); return
        }
        // A single movie with several versions: play only the one being watched.
        // label is only set for multi-file folders/episodes, so it marks a series reliably
        val isEpisodes = list.size >= 2 && (p.label.isNotEmpty() || list.count { Titles.episode(it.name) != null } >= 2)
        if (isEpisodes) play(ctx, list, idx, p.title, p.detailUrl, fromStart, items)
        else play(ctx, listOf(list[idx]), 0, p.title, p.detailUrl, fromStart, items)
    }
}
