package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import com.fluxtv.app.R
import org.xml.sax.InputSource

/**
 * Desktop stand-in for Android's painterResource(R.drawable.x): the app's own vector XML files, read by
 * Compose for Desktop's loader. (A real port would move them to Compose Multiplatform resources.)
 */
@Composable
fun painterResource(id: Int): Painter {
    val density = LocalDensity.current
    val name = R.drawable.names.getValue(id)
    val vector = remember(id, density) {
        val stream = R::class.java.getResourceAsStream("/drawable/$name.xml") ?: error("No drawable/$name.xml")
        stream.use { loadXmlImageVector(InputSource(it), density) }
    }
    return rememberVectorPainter(vector)
}
