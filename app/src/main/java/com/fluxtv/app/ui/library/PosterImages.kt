package com.fluxtv.app.ui.library

import android.content.Context
import coil.ImageLoader
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale

/**
 * A poster or a picture as the grid and the pages show it: decoded at [widthPx] by [heightPx] (2:3,
 * a poster's shape, unless told otherwise) rather than at the provider's full size, filling its
 * frame. The grid's posters are read ahead with this same request, so that the card finds the one
 * read ahead in memory rather than reading it again.
 *
 * A wide picture, such as a page's background, needs a wide size: in a poster's tall frame a wide
 * picture only fills it at full height, so a 1920 by 1080 background was decoded whole (8 MB), and a
 * larger one at 2560 by 1440 (15 MB), where 960 by 540 takes 2 MB.
 */
fun posterRequest(context: Context, url: String, widthPx: Int, heightPx: Int = widthPx * 3 / 2): ImageRequest =
    ImageRequest.Builder(context)
        .data(url)
        .size(widthPx, heightPx)
        .scale(Scale.FILL)
        .precision(Precision.INEXACT)
        .build()

private var posterLoader: ImageLoader? = null

/**
 * The image loader for posters: the app's ([imageLoader]), with the same memory and disk caches, but
 * a poster already on the box is shown from there without asking its server again. A poster keeps its
 * address; an image server that sends no caching headers had Coil ask it again each time a poster
 * showed, so a category's posters came one after another even when they were all on the box.
 * Main thread only.
 */
fun posterLoader(context: Context): ImageLoader =
    posterLoader ?: context.applicationContext.imageLoader.newBuilder()
        .respectCacheHeaders(false)
        .build()
        .also { posterLoader = it }
