package app.spendsense.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Colours offered for accounts and categories. Mid-tone so white icons stay readable on them. */
object SpendSensePalette {
    val colors: List<Long> = listOf(
        0xFFE5734BL, 0xFFEF5350L, 0xFFEC407AL, 0xFFAB47BCL, 0xFF7E57C2L, 0xFF5C6BC0L,
        0xFF42A5F5L, 0xFF29B6F6L, 0xFF26A69AL, 0xFF4CAF50L, 0xFF9CCC65L, 0xFFFFA726L,
        0xFF8D6E63L, 0xFF78909CL, 0xFF2E7D32L, 0xFF1565C0L,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPicker(selected: Long?, onSelect: (Long) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SpendSensePalette.colors.forEachIndexed { index, argb ->
            val isSelected = argb == selected
            Box(
                Modifier
                    .size(40.dp)
                    .background(Color(argb), CircleShape)
                    .border(if (isSelected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                    .clickable { onSelect(argb) }
                    .semantics {
                        contentDescription = "Colour ${index + 1}"
                        this.selected = isSelected
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White)
            }
        }
    }
}

/** A coloured circle with the item's icon, or its first letter when it has no known icon. */
@Composable
fun ColorAvatar(colorArgb: Long?, iconKey: String?, name: String, modifier: Modifier = Modifier, size: Int = 36) {
    val icon = iconKey?.let(CategoryIcons::forKey)
    Box(
        modifier.size(size.dp).background(colorArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.secondaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size((size * 0.55).dp))
        } else {
            Text(name.trim().take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.titleSmall)
        }
    }
}
