package com.fluxtv.app.ui.startup

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.AppName
import com.fluxtv.app.data.remote.LoadStep
import com.fluxtv.app.ui.components.loadStepCount
import com.fluxtv.app.ui.components.loadStepLabel
import com.fluxtv.app.ui.easymode.ConnectionBadge
import com.fluxtv.app.ui.easymode.ConnectionNotice
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnSurface

/**
 * Minimal, unobtrusive startup feedback (REQ-START-005/006). No technical detail; just a calm
 * wordmark and a gently pulsing status line while the first channel is prepared. [networkLost]:
 * Android reports no network, said under it, as the reason a first start without saved channels
 * waits (the start-up goes on by itself once the network is back). [progress]: a first start
 * without saved channels is loading the playlist, and this is where it is, said quietly under the
 * status line, with the channels counted as they arrive.
 */
@Composable
fun StartingScreen(message: String, networkLost: Boolean = false, progress: LoadStep? = null) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "alpha"
    )
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(AppName, style = TextStyle(color = FluxAccent, fontSize = 56.sp, fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(24.dp))
            BasicText(
                message,
                // Read as the layer is drawn: the pulse redraws the line, without composing the screen
                // again at every frame while the playlist is read.
                modifier = Modifier.graphicsLayer { this.alpha = alpha },
                style = TextStyle(color = FluxOnSurface, fontSize = 24.sp)
            )
            if (progress != null && !networkLost) {
                Spacer(Modifier.height(20.dp))
                BasicText(
                    listOfNotNull(loadStepLabel(progress, ""), loadStepCount(progress)).joinToString("  ·  "),
                    style = TextStyle(color = FluxMuted, fontSize = 18.sp)
                )
            }
            if (networkLost) {
                Spacer(Modifier.height(32.dp))
                ConnectionBadge(ConnectionNotice.NO_NETWORK)
            }
        }
    }
}
