package org.xinutec.volume

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** The Pixel 11's own colours, read off it, so a picture here looks as it does there. */
object PhoneColours {
    val dark =
        darkColorScheme(
            primary = Color(0xffc2c6d6),
            onPrimary = Color(0xff3b404d),
            primaryContainer = Color(0xff424754),
            onPrimaryContainer = Color(0xffccd0e0),
            secondary = Color(0xff9d9da4),
            onSecondary = Color(0xff1e2025),
            secondaryContainer = Color(0xff3a3b41),
            onSecondaryContainer = Color(0xffbfbfc5),
            tertiary = Color(0xffe5deff),
            onTertiary = Color(0xff524e6a),
            tertiaryContainer = Color(0xffd7d0f1),
            onTertiaryContainer = Color(0xff4a4661),
            background = Color(0xff0e0e0f),
            onBackground = Color(0xffe7e5e8),
            surface = Color(0xff0e0e0f),
            onSurface = Color(0xffe7e5e8),
            surfaceVariant = Color(0xff252628),
            onSurfaceVariant = Color(0xffacaaad),
            error = Color(0xffee7d77),
            onError = Color(0xff490106),
            errorContainer = Color(0xff7f2927),
            onErrorContainer = Color(0xffff9993),
            outline = Color(0xff767578),
            outlineVariant = Color(0xff48484a),
            surfaceBright = Color(0xff2c2c2f),
            surfaceDim = Color(0xff0e0e0f),
            surfaceContainer = Color(0xff19191b),
            surfaceContainerHigh = Color(0xff1f1f21),
            surfaceContainerHighest = Color(0xff252628),
            surfaceContainerLow = Color(0xff131314),
            surfaceContainerLowest = Color(0xff000000),
        )
    val light =
        lightColorScheme(
            primary = Color(0xff5a5e6c),
            onPrimary = Color(0xfff7f7ff),
            primaryContainer = Color(0xffdee2f2),
            onPrimaryContainer = Color(0xff4d515f),
            secondary = Color(0xff5e5f65),
            onSecondary = Color(0xfff9f8ff),
            secondaryContainer = Color(0xffe2e2e9),
            onSecondaryContainer = Color(0xff505157),
            tertiary = Color(0xff605c78),
            onTertiary = Color(0xfffcf7ff),
            tertiaryContainer = Color(0xffd7d0f1),
            onTertiaryContainer = Color(0xff4a4661),
            background = Color(0xfffcf8f9),
            onBackground = Color(0xff323235),
            surface = Color(0xfffcf8f9),
            onSurface = Color(0xff323235),
            surfaceVariant = Color(0xffe4e2e5),
            onSurfaceVariant = Color(0xff5f5f61),
            error = Color(0xff9f403d),
            onError = Color(0xfffff7f6),
            errorContainer = Color(0xfffe8983),
            onErrorContainer = Color(0xff752121),
            outline = Color(0xff7b7a7d),
            outlineVariant = Color(0xffb3b1b4),
            surfaceBright = Color(0xfffcf8f9),
            surfaceDim = Color(0xffdbd9dd),
            surfaceContainer = Color(0xfff0edef),
            surfaceContainerHigh = Color(0xffeae7ea),
            surfaceContainerHighest = Color(0xffe4e2e5),
            surfaceContainerLow = Color(0xfff6f3f4),
            surfaceContainerLowest = Color(0xffffffff),
        )
}
