package com.fluxtv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import com.fluxtv.app.data.m3u.M3uParser
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.playback.PlaybackProblem
import com.fluxtv.app.ui.easymode.ChannelListOverlay
import com.fluxtv.app.ui.easymode.ChannelSearchIndex
import com.fluxtv.app.ui.easymode.ReconnectingScreen
import com.fluxtv.app.ui.theme.FluxTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Draws FluxTV's own screens with Compose for Desktop, off screen, at a TV's 1920 × 1080 (density 2,
 * as a 1080p Android TV has it): a playlist read by FluxTV's M3U parser, in its channel list, and its
 * recovery screen. Nothing here is drawn by this file; it only hands the app's composables their data.
 */
fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "showcase").apply { mkdirs() }
    val playlist = buildString {
        appendLine("#EXTM3U")
        val groups = mapOf(
            "UK| NEWS" to listOf("UK| BBC NEWS HD", "UK| SKY NEWS HD", "UK| GB NEWS", "UK| AL JAZEERA ENGLISH", "UK| CNN INTERNATIONAL", "UK| EURONEWS"),
            "UK| ENTERTAINMENT" to listOf("UK| BBC ONE HD", "UK| BBC TWO HD", "UK| ITV1 HD", "UK| CHANNEL 4 HD", "UK| CHANNEL 5", "UK| E4", "UK| DAVE"),
            "UK| SPORTS" to listOf("UK| SKY SPORTS MAIN EVENT FHD", "UK| SKY SPORTS FOOTBALL", "UK| TNT SPORTS 1", "UK| EUROSPORT 1"),
            "UK| KIDS" to listOf("UK| CBEEBIES", "UK| CBBC", "UK| CARTOON NETWORK", "UK| NICKELODEON"),
            "UK| DOCUMENTARIES" to listOf("UK| NATIONAL GEOGRAPHIC", "UK| DISCOVERY", "UK| HISTORY")
        )
        var n = 0
        groups.forEach { (group, names) -> names.forEach { name ->
            appendLine("#EXTINF:-1 group-title=\"$group\",$name"); appendLine("http://example.invalid/live/${n++}.ts")
        } }
    }
    val channels = M3uParser.parse(playlist.reader().buffered()).entries.mapIndexed { i, e ->
        Channel(stableId = e.url, number = i + 1, name = e.name, url = e.url, group = e.group)
    }
    val byGroup = channels.groupBy { it.group.orEmpty() }
    val favorites = setOf(channels[0].stableId, channels[6].stableId, channels[13].stableId)

    render(File(out, "channel-list.png")) {
        ChannelListOverlay(
            allChannels = channels, byGroup = byGroup, searchIndex = ChannelSearchIndex(channels),
            favorites = favorites, currentId = channels[6].stableId, startKey = "UK| ENTERTAINMENT",
            pane = BrowsePane.CHANNELS, onPaneChange = {}, onSelect = {}, onToggleFavorite = {}, onOpenSettings = {}
        )
    }
    render(File(out, "reconnecting.png")) { ReconnectingScreen(channels[6], PlaybackProblem.REFUSED) }
    println("Wrote ${out.listFiles()!!.joinToString { it.name }} to $out")
}

private fun render(file: File, content: @Composable () -> Unit) {
    val scene = ImageComposeScene(1920, 1080, Density(2f)) {
        FluxTheme { Box(Modifier.fillMaxSize().background(Color(0xFF1B2A3D))) { content() } }
    }
    // A few frames, a second apart, so that focus and the opening animations have settled.
    var image = scene.render(0)
    for (i in 1..4) image = scene.render(i * 1_000_000_000L)
    file.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
}
