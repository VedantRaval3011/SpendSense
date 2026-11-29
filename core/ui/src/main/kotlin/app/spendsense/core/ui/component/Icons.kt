package app.spendsense.core.ui.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Icons not included in material-icons-core, drawn here to avoid the very large extended icon set.
 * Paths follow the Material Symbols 24dp grid.
 */
object SpendSenseIcons {

    private fun icon(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .path(fill = SolidColor(Color.Black), pathBuilder = block)
            .build()

    /** Wallet, for Budgets. */
    val Budgets: ImageVector by lazy {
        icon("Budgets") {
            moveTo(21f, 18f); verticalLineTo(19f)
            curveTo(21f, 20.1f, 20.1f, 21f, 19f, 21f); horizontalLineTo(5f)
            curveTo(3.89f, 21f, 3f, 20.1f, 3f, 19f); verticalLineTo(5f)
            curveTo(3f, 3.9f, 3.89f, 3f, 5f, 3f); horizontalLineTo(19f)
            curveTo(20.1f, 3f, 21f, 3.9f, 21f, 5f); verticalLineTo(6f); horizontalLineTo(12f)
            curveTo(10.89f, 6f, 10f, 6.9f, 10f, 8f); verticalLineTo(16f)
            curveTo(10f, 17.1f, 10.89f, 18f, 12f, 18f); close()
            moveTo(12f, 16f); horizontalLineTo(22f); verticalLineTo(8f); horizontalLineTo(12f); close()
            moveTo(16f, 13.5f)
            curveTo(15.17f, 13.5f, 14.5f, 12.83f, 14.5f, 12f)
            curveTo(14.5f, 11.17f, 15.17f, 10.5f, 16f, 10.5f)
            curveTo(16.83f, 10.5f, 17.5f, 11.17f, 17.5f, 12f)
            curveTo(17.5f, 12.83f, 16.83f, 13.5f, 16f, 13.5f); close()
        }
    }

    /** Pie chart, for Analytics. */
    val Analytics: ImageVector by lazy {
        icon("Analytics") {
            moveTo(11f, 2f); verticalLineTo(22f)
            curveTo(5.9f, 21.5f, 2f, 17.2f, 2f, 12f)
            curveTo(2f, 6.8f, 5.9f, 2.5f, 11f, 2f); close()
            moveTo(13.03f, 2f); verticalLineTo(10.99f); horizontalLineTo(22f)
            curveTo(21.53f, 6.25f, 17.76f, 2.47f, 13.03f, 2f); close()
            moveTo(13.03f, 13.01f); verticalLineTo(22f)
            curveTo(17.77f, 21.53f, 21.53f, 17.75f, 22f, 13.01f); close()
        }
    }

    /** Receipt list, for Transactions. */
    val Transactions: ImageVector by lazy {
        icon("Transactions") {
            moveTo(19.5f, 3.5f); lineTo(18f, 2f); lineTo(16.5f, 3.5f); lineTo(15f, 2f); lineTo(13.5f, 3.5f)
            lineTo(12f, 2f); lineTo(10.5f, 3.5f); lineTo(9f, 2f); lineTo(7.5f, 3.5f); lineTo(6f, 2f); lineTo(4.5f, 3.5f); lineTo(3f, 2f)
            verticalLineTo(22f); lineTo(4.5f, 20.5f); lineTo(6f, 22f); lineTo(7.5f, 20.5f); lineTo(9f, 22f); lineTo(10.5f, 20.5f)
            lineTo(12f, 22f); lineTo(13.5f, 20.5f); lineTo(15f, 22f); lineTo(16.5f, 20.5f); lineTo(18f, 22f); lineTo(19.5f, 20.5f); lineTo(21f, 22f)
            verticalLineTo(2f); close()
            moveTo(19f, 19.09f); horizontalLineTo(5f); verticalLineTo(4.91f); horizontalLineTo(19f); close()
            moveTo(6f, 15f); horizontalLineTo(18f); verticalLineTo(17f); horizontalLineTo(6f); close()
            moveTo(6f, 11f); horizontalLineTo(18f); verticalLineTo(13f); horizontalLineTo(6f); close()
            moveTo(6f, 7f); horizontalLineTo(18f); verticalLineTo(9f); horizontalLineTo(6f); close()
        }
    }

    /** Arrow pointing down into a tray, for income. */
    val Income: ImageVector by lazy {
        icon("Income") {
            moveTo(19f, 9f); horizontalLineTo(15f); verticalLineTo(3f); horizontalLineTo(9f); verticalLineTo(9f); horizontalLineTo(5f)
            lineTo(12f, 16f); close()
            moveTo(5f, 18f); verticalLineTo(20f); horizontalLineTo(19f); verticalLineTo(18f); close()
        }
    }

    /** Arrow pointing up out of a tray, for expenses. */
    val Expense: ImageVector by lazy {
        icon("Expense") {
            moveTo(9f, 16f); horizontalLineTo(15f); verticalLineTo(10f); horizontalLineTo(19f); lineTo(12f, 3f); lineTo(5f, 10f)
            horizontalLineTo(9f); close()
            moveTo(5f, 18f); horizontalLineTo(19f); verticalLineTo(20f); horizontalLineTo(5f); close()
        }
    }
}
