package com.fluxtv.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.imageLoader
import kotlinx.coroutines.delay

/**
 * How many times the network has come back since FluxTV started (NetworkMonitor.returns), for
 * [NetworkImage]. Provided at the root of the screens (FluxApp).
 */
val LocalNetworkReturns = compositionLocalOf { 0 }

/** A network that has only just connected can need a moment more before addresses resolve. */
private const val NETWORK_SETTLE_MS = 2_000L

/**
 * A picture from the network (a channel's logo, a film's poster), as Coil's AsyncImage, asked for
 * again once the network has come back if it could not be loaded. One that failed while the Wi-Fi was
 * gone stayed blank after it was back, until it was scrolled out of sight and back, or for good on a
 * screen that does not scroll. A picture that loaded is not asked for again, nor is one that fails
 * with the network there (a logo the provider no longer has) more than once per return. [imageLoader]:
 * the app's when none is given.
 */
@Composable
fun NetworkImage(
    model: Any?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    imageLoader: ImageLoader? = null
) {
    val loader = imageLoader ?: LocalContext.current.imageLoader
    val returns = LocalNetworkReturns.current
    var attempt by remember(model) { mutableIntStateOf(0) }
    // The network's count of returns when this try started, and whether it failed.
    var triedAt by remember(model) { mutableIntStateOf(returns) }
    var failed by remember(model) { mutableStateOf(false) }
    if (failed && returns != triedAt) {
        LaunchedEffect(returns) {
            delay(NETWORK_SETTLE_MS)
            triedAt = returns
            failed = false
            attempt++
        }
    }
    key(attempt) {
        AsyncImage(
            model = model,
            contentDescription = null,
            imageLoader = loader,
            modifier = modifier,
            contentScale = contentScale,
            onSuccess = { failed = false },
            onError = { failed = true }
        )
    }
}
