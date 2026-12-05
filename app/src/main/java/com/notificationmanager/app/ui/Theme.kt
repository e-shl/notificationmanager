package com.notificationmanager.app.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

object EmeraldPalette {
    val Primary = Color(0xFF66BB6A)
    val OnPrimary = Color(0xFF062610)
    val PrimaryContainer = Color(0xFF183D27)
    val OnPrimaryContainer = Color(0xFFC8E6C9)

    val Secondary = Color(0xFF9CCC9C)
    val OnSecondary = Color(0xFF112915)
    val SecondaryContainer = Color(0xFF1A3323)
    val OnSecondaryContainer = Color(0xFFD5E8D7)

    val Tertiary = Color(0xFF4DB6AC)

    val Background = Color(0xFF050606)
    val OnBackground = Color(0xFFE6ECE8)
    val Surface = Color(0xFF050606)
    val OnSurface = Color(0xFFE6ECE8)

    val SurfaceVariant = Color(0xFF172E21)
    val OnSurfaceVariant = Color(0xFFB4C4B9)

    val SurfaceContainerLowest = Color(0xFF000000)
    val SurfaceContainerLow = Color(0xFF102117)
    val SurfaceContainer = Color(0xFF14291D)
    val SurfaceContainerHigh = Color(0xFF193324)
    val SurfaceContainerHighest = Color(0xFF203F2D)

    val Outline = Color(0xFF5A7A66)
    val OutlineVariant = Color(0xFF2B523B)

    val StatusSafe = Color(0xFF4CAF50)
    val StatusWarning = Color(0xFFFFA726)
    val StatusDanger = Color(0xFFEF5350)
    val StatusInfo = Color(0xFF42A5F5)
    val StatusSleep = Color(0xFFBA68C8)
}

val EmeraldDarkColorScheme = darkColorScheme(
    primary = EmeraldPalette.Primary,
    onPrimary = EmeraldPalette.OnPrimary,
    primaryContainer = EmeraldPalette.PrimaryContainer,
    onPrimaryContainer = EmeraldPalette.OnPrimaryContainer,
    secondary = EmeraldPalette.Secondary,
    onSecondary = EmeraldPalette.OnSecondary,
    secondaryContainer = EmeraldPalette.SecondaryContainer,
    onSecondaryContainer = EmeraldPalette.OnSecondaryContainer,
    tertiary = EmeraldPalette.Tertiary,
    background = EmeraldPalette.Background,
    onBackground = EmeraldPalette.OnBackground,
    surface = EmeraldPalette.Surface,
    onSurface = EmeraldPalette.OnSurface,
    surfaceVariant = EmeraldPalette.SurfaceVariant,
    onSurfaceVariant = EmeraldPalette.OnSurfaceVariant,
    surfaceContainerLowest = EmeraldPalette.SurfaceContainerLowest,
    surfaceContainerLow = EmeraldPalette.SurfaceContainerLow,
    surfaceContainer = EmeraldPalette.SurfaceContainer,
    surfaceContainerHigh = EmeraldPalette.SurfaceContainerHigh,
    surfaceContainerHighest = EmeraldPalette.SurfaceContainerHighest,
    outline = EmeraldPalette.Outline,
    outlineVariant = EmeraldPalette.OutlineVariant
)