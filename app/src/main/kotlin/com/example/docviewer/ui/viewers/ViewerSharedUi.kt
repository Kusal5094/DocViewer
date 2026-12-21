package com.example.docviewer.ui.viewers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.docviewer.data.ReadingTheme
import com.example.docviewer.ui.AppIcons

/**
 * Ensures text inputs inside document viewers always contrast cleanly against
 * the active ReadingTheme (Light, Sepia, Dark, High Contrast) regardless of
 * whether the Android system theme is in Dark or Light mode.
 */
@Composable
fun readingTextFieldColors(readingTheme: ReadingTheme): TextFieldColors =
    OutlinedTextFieldDefaults.colors(
        focusedTextColor = readingTheme.text,
        unfocusedTextColor = readingTheme.text,
        focusedContainerColor = readingTheme.surface,
        unfocusedContainerColor = readingTheme.surface,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = readingTheme.border,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = readingTheme.secondaryText,
        focusedPlaceholderColor = readingTheme.secondaryText,
        unfocusedPlaceholderColor = readingTheme.secondaryText,
        cursorColor = MaterialTheme.colorScheme.primary,
    )

/**
 * Compact floating Go-to-Top / Go-to-Bottom quick-jump buttons for long documents.
 */
@Composable
fun QuickTopBottomButtons(
    onGoTop: () -> Unit,
    onGoBottom: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
            shape = CircleShape,
            shadowElevation = 4.dp,
            modifier = Modifier.size(40.dp),
        ) {
            IconButton(onClick = onGoTop) {
                Icon(
                    imageVector = AppIcons.ArrowUp,
                    contentDescription = "Go to top",
                    tint = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Surface(
            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
            shape = CircleShape,
            shadowElevation = 4.dp,
            modifier = Modifier.size(40.dp),
        ) {
            IconButton(onClick = onGoBottom) {
                Icon(
                    imageVector = AppIcons.ArrowDown,
                    contentDescription = "Go to bottom",
                    tint = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
