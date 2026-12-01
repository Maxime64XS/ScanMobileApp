package fr.scanmobile.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun ScanMobileTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xFF9CC2FF))
        else -> lightColorScheme(primary = Color(0xFF1E5AA8))
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/** Quelques icônes absentes du jeu d'icônes de base. */
object AppIcons {
    private fun icon(name: String, path: String, evenOdd: Boolean = false) = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(
        pathData = addPathNodes(path),
        fill = SolidColor(Color.Black),
        pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
    ).build()

    val Camera = icon(
        "camera",
        "M4,7 L8,7 L10,5 L14,5 L16,7 L20,7 L20,19 L4,19 Z M12,9.5 A3.5,3.5 0 1,0 12,16.5 A3.5,3.5 0 1,0 12,9.5 Z",
        evenOdd = true,
    )

    val Crop = icon(
        "crop",
        "M17,15 L19,15 L19,7 C19,5.9 18.1,5 17,5 L9,5 L9,7 L17,7 Z M7,17 L7,1 L5,1 L5,5 L1,5 L1,7 L5,7 L5,17 " +
            "C5,18.1 5.9,19 7,19 L17,19 L17,23 L19,23 L19,19 L23,19 L23,17 Z",
    )

    /** Disque à moitié rempli (contraste) : filtres. */
    val Contrast = icon(
        "contrast",
        "M12,2 A10,10 0 1,0 12,22 A10,10 0 1,0 12,2 Z M12,4 A8,8 0 0,1 12,20 Z",
        evenOdd = true,
    )

    val Folder = icon(
        "folder",
        "M3,5 L10,5 L12,7 L21,7 L21,19 L3,19 Z",
    )
}
