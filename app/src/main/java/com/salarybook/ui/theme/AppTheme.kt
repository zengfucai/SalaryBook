package com.salarybook.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Navy = Color(0xFF193B68)
val PrimaryBlue = Color(0xFF2864B4)
val IncomeGreen = Color(0xFF159B70)
val ExpenseRed = Color(0xFFE45B60)
val PageBackground = Color(0xFFF5F7FB)
val CardWhite = Color(0xFFFFFFFF)
val SecondaryText = Color(0xFF8792A5)

private val SalaryColorScheme = lightColorScheme(
    primary = PrimaryBlue,
    onPrimary = Color.White,
    secondary = IncomeGreen,
    background = PageBackground,
    surface = CardWhite,
    surfaceVariant = Color(0xFFEEF2F7),
    onSurface = Color(0xFF202B3C),
    onSurfaceVariant = SecondaryText,
    onBackground = Color(0xFF202B3C),
    outline = Color(0xFFB8C2D0),
    outlineVariant = Color(0xFFECEFF3),
    error = ExpenseRed
)

private val SalaryDarkColorScheme = darkColorScheme(
    primary = Color(0xFF7FB0F0),
    onPrimary = Color(0xFF0E2A4D),
    secondary = Color(0xFF5FD0A6),
    background = Color(0xFF0F151E),
    surface = Color(0xFF19212C),
    surfaceVariant = Color(0xFF232D3B),
    onSurface = Color(0xFFE6ECF5),
    onSurfaceVariant = Color(0xFF9AA8BC),
    onBackground = Color(0xFFE6ECF5),
    outline = Color(0xFF3A4658),
    outlineVariant = Color(0xFF2A3442),
    error = Color(0xFFFF8A8F)
)

@Composable
fun SalaryBookTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) SalaryDarkColorScheme else SalaryColorScheme,
        content = content
    )
}