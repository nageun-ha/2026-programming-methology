package com.example.prm_project.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// surfaceVariant·secondaryContainer는 휴식(REST)·보조 표면, outline·outlineVariant는 카드·구분선 1dp 보더로 쓴다.
private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = Color.Black,
    primaryContainer = DarkPrimary,
    onPrimaryContainer = Color.Black,
    secondary = DarkRestText,
    onSecondary = Color.Black,
    secondaryContainer = DarkRestLane,
    onSecondaryContainer = DarkText,
    tertiary = DarkGreat,
    onTertiary = Color.Black,
    tertiaryContainer = DarkRestLane,
    onTertiaryContainer = DarkText,
    background = DarkBackground,
    onBackground = DarkText,
    surface = DarkSurface,
    surfaceBright = DarkRestLane,
    surfaceDim = DarkBackground,
    surfaceContainerLowest = DarkSurface,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurface,
    surfaceContainerHighest = DarkSurface,
    onSurface = DarkText,
    surfaceVariant = DarkRestLane,
    onSurfaceVariant = DarkRestText,
    inverseSurface = LightSurface,
    inverseOnSurface = LightText,
    inversePrimary = LightPrimary,
    outline = DarkBorder,
    outlineVariant = DarkBorder,
    error = WarningRed,
    onError = Color.White,
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = LightPrimary,
    onPrimaryContainer = Color.White,
    secondary = LightRestText,
    onSecondary = Color.White,
    secondaryContainer = LightRestLane,
    onSecondaryContainer = LightText,
    tertiary = LightGreat,
    onTertiary = Color.White,
    tertiaryContainer = LightRestLane,
    onTertiaryContainer = LightText,
    background = LightBackground,
    onBackground = LightText,
    surface = LightSurface,
    surfaceBright = LightSurface,
    surfaceDim = LightRestLane,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurface,
    surfaceContainerHighest = LightSurface,
    onSurface = LightText,
    surfaceVariant = LightRestLane,
    onSurfaceVariant = LightRestText,
    inverseSurface = DarkSurface,
    inverseOnSurface = DarkText,
    inversePrimary = DarkPrimary,
    outline = LightBorder,
    outlineVariant = LightBorder,
    error = WarningRed,
    onError = Color.White,
)

@Composable
fun Prm_projectTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // 디자인 컬러를 고정하기 위해 기본값은 false다. 켜면 Android 12+에서 배경화면 색을 따른다.
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
