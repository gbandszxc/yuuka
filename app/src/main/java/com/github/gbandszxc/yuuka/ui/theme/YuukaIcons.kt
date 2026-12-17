package com.github.gbandszxc.yuuka.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object YuukaIcons {
    val Back: ImageVector by lazy {
        strokeIcon("Back") {
            moveTo(15f, 5f)
            lineTo(8f, 12f)
            lineTo(15f, 19f)
        }
    }

    val Forward: ImageVector by lazy {
        strokeIcon("Forward") {
            moveTo(9f, 5f)
            lineTo(16f, 12f)
            lineTo(9f, 19f)
        }
    }

    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh") {
            moveTo(20f, 11f)
            arcTo(8f, 8f, 0f, isMoreThanHalf = false, isPositiveArc = false, 5.6f, 6.4f)
            lineTo(4f, 8f)
            moveTo(4f, 4f)
            lineTo(4f, 8f)
            lineTo(8f, 8f)
            moveTo(4f, 13f)
            arcTo(8f, 8f, 0f, isMoreThanHalf = false, isPositiveArc = false, 18.4f, 17.6f)
            lineTo(20f, 16f)
            moveTo(20f, 20f)
            lineTo(20f, 16f)
            lineTo(16f, 16f)
        }
    }

    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            moveTo(6f, 6f)
            lineTo(18f, 18f)
            moveTo(18f, 6f)
            lineTo(6f, 18f)
        }
    }

    val Plus: ImageVector by lazy {
        strokeIcon("Plus") {
            moveTo(12f, 5f)
            lineTo(12f, 19f)
            moveTo(5f, 12f)
            lineTo(19f, 12f)
        }
    }

    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            moveTo(17f, 10.5f)
            arcTo(6.5f, 6.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4f, 10.5f)
            arcTo(6.5f, 6.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 17f, 10.5f)
            close()
            moveTo(15.2f, 15.2f)
            lineTo(20f, 20f)
        }
    }

    val MenuDots: ImageVector by lazy {
        strokeIcon("MenuDots") {
            moveTo(12f, 6.2f)
            lineTo(12f, 6.3f)
            moveTo(12f, 12f)
            lineTo(12f, 12.1f)
            moveTo(12f, 17.8f)
            lineTo(12f, 17.9f)
        }
    }

    val MenuLines: ImageVector by lazy {
        strokeIcon("MenuLines") {
            moveTo(4f, 7f)
            lineTo(20f, 7f)
            moveTo(4f, 12f)
            lineTo(20f, 12f)
            moveTo(4f, 17f)
            lineTo(20f, 17f)
        }
    }

    val Home: ImageVector by lazy {
        strokeIcon("Home") {
            moveTo(4f, 10.5f)
            lineTo(12f, 4f)
            lineTo(20f, 10.5f)
            lineTo(20f, 19.5f)
            lineTo(14.5f, 19.5f)
            lineTo(14.5f, 14f)
            lineTo(9.5f, 14f)
            lineTo(9.5f, 19.5f)
            lineTo(4f, 19.5f)
            close()
        }
    }

    val Bookmark: ImageVector by lazy {
        strokeIcon("Bookmark") {
            moveTo(6.5f, 4f)
            lineTo(17.5f, 4f)
            lineTo(17.5f, 20f)
            lineTo(12f, 16f)
            lineTo(6.5f, 20f)
            close()
        }
    }

    val BookmarkFilled: ImageVector by lazy {
        fillIcon("BookmarkFilled") {
            moveTo(6.5f, 4f)
            lineTo(17.5f, 4f)
            lineTo(17.5f, 20f)
            lineTo(12f, 16f)
            lineTo(6.5f, 20f)
            close()
        }
    }

    val Folder: ImageVector by lazy {
        strokeIcon("Folder") {
            moveTo(3.5f, 6.5f)
            lineTo(9.5f, 6.5f)
            lineTo(11.5f, 8.8f)
            lineTo(20.5f, 8.8f)
            lineTo(20.5f, 18.5f)
            lineTo(3.5f, 18.5f)
            close()
        }
    }

    val History: ImageVector by lazy {
        strokeIcon("History") {
            moveTo(12f, 4.5f)
            arcTo(7.5f, 7.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4.8f, 14.2f)
            moveTo(4.8f, 7.2f)
            lineTo(4.8f, 10.5f)
            lineTo(8.1f, 10.5f)
            moveTo(12f, 8.5f)
            lineTo(12f, 12.2f)
            lineTo(14.8f, 14f)
        }
    }

    val Download: ImageVector by lazy {
        strokeIcon("Download") {
            moveTo(12f, 4.5f)
            lineTo(12f, 15.5f)
            moveTo(7.5f, 11.2f)
            lineTo(12f, 15.8f)
            lineTo(16.5f, 11.2f)
            moveTo(5f, 19.2f)
            lineTo(19f, 19.2f)
        }
    }

    val Script: ImageVector by lazy {
        strokeIcon("Script") {
            moveTo(8.5f, 7.5f)
            lineTo(4f, 12f)
            lineTo(8.5f, 16.5f)
            moveTo(15.5f, 7.5f)
            lineTo(20f, 12f)
            lineTo(15.5f, 16.5f)
            moveTo(13.2f, 6f)
            lineTo(10.8f, 18f)
        }
    }

    val Plugin: ImageVector by lazy {
        strokeIcon("Plugin") {
            moveTo(7f, 4.5f)
            lineTo(17f, 4.5f)
            lineTo(17f, 9f)
            lineTo(19.5f, 9f)
            lineTo(19.5f, 14.5f)
            lineTo(17f, 14.5f)
            lineTo(17f, 19.5f)
            lineTo(7f, 19.5f)
            close()
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("Settings") {
            moveTo(15f, 12f)
            arcTo(3f, 3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9f, 12f)
            arcTo(3f, 3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15f, 12f)
            close()
            moveTo(10.3f, 2.3f)
            lineTo(13.7f, 2.3f)
            lineTo(14.7f, 5.3f)
            lineTo(17.6f, 4f)
            lineTo(20f, 6.4f)
            lineTo(18.7f, 9.3f)
            lineTo(21.7f, 10.3f)
            lineTo(21.7f, 13.7f)
            lineTo(18.7f, 14.7f)
            lineTo(20f, 17.6f)
            lineTo(17.6f, 20f)
            lineTo(14.7f, 18.7f)
            lineTo(13.7f, 21.7f)
            lineTo(10.3f, 21.7f)
            lineTo(9.3f, 18.7f)
            lineTo(6.4f, 20f)
            lineTo(4f, 17.6f)
            lineTo(5.3f, 14.7f)
            lineTo(2.3f, 13.7f)
            lineTo(2.3f, 10.3f)
            lineTo(5.3f, 9.3f)
            lineTo(4f, 6.4f)
            lineTo(6.4f, 4f)
            lineTo(9.3f, 5.3f)
            close()
        }
    }

    val Incognito: ImageVector by lazy {
        strokeIcon("Incognito") {
            moveTo(3.5f, 11f)
            lineTo(20.5f, 11f)
            moveTo(6.2f, 11f)
            lineTo(8.2f, 5.5f)
            lineTo(15.8f, 5.5f)
            lineTo(17.8f, 11f)
            moveTo(9.8f, 16.2f)
            arcTo(2.3f, 2.3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 5.2f, 16.2f)
            arcTo(2.3f, 2.3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9.8f, 16.2f)
            close()
            moveTo(18.8f, 16.2f)
            arcTo(2.3f, 2.3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 14.2f, 16.2f)
            arcTo(2.3f, 2.3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 18.8f, 16.2f)
            close()
            moveTo(9.8f, 16.2f)
            lineTo(14.2f, 16.2f)
        }
    }

    val Desktop: ImageVector by lazy {
        strokeIcon("Desktop") {
            moveTo(4f, 5.2f)
            lineTo(20f, 5.2f)
            lineTo(20f, 15.6f)
            lineTo(4f, 15.6f)
            close()
            moveTo(9f, 19f)
            lineTo(15f, 19f)
            moveTo(12f, 15.6f)
            lineTo(12f, 19f)
        }
    }

    val Lock: ImageVector by lazy {
        strokeIcon("Lock") {
            moveTo(6.5f, 11f)
            lineTo(17.5f, 11f)
            lineTo(17.5f, 19.2f)
            lineTo(6.5f, 19.2f)
            close()
            moveTo(8.5f, 11f)
            lineTo(8.5f, 8f)
            arcTo(3.5f, 3.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 15.5f, 8f)
            lineTo(15.5f, 11f)
        }
    }

    val Globe: ImageVector by lazy {
        strokeIcon("Globe") {
            moveTo(20f, 12f)
            arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4f, 12f)
            arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20f, 12f)
            close()
            moveTo(4.4f, 12f)
            lineTo(19.6f, 12f)
            moveTo(12f, 4f)
            arcTo(10f, 10f, 0f, isMoreThanHalf = false, isPositiveArc = true, 12f, 20f)
            moveTo(12f, 4f)
            arcTo(10f, 10f, 0f, isMoreThanHalf = false, isPositiveArc = false, 12f, 20f)
        }
    }

    val Shield: ImageVector by lazy {
        strokeIcon("Shield") {
            moveTo(12f, 3.8f)
            lineTo(19f, 6.8f)
            lineTo(19f, 12.2f)
            arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 12f, 20.2f)
            arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 5f, 12.2f)
            lineTo(5f, 6.8f)
            close()
        }
    }

    val CloudSync: ImageVector by lazy {
        strokeIcon("CloudSync") {
            moveTo(7.2f, 17.2f)
            lineTo(17.2f, 17.2f)
            arcTo(3.6f, 3.6f, 0f, isMoreThanHalf = false, isPositiveArc = false, 17.8f, 10.1f)
            arcTo(5.2f, 5.2f, 0f, isMoreThanHalf = false, isPositiveArc = false, 7.8f, 8.8f)
            arcTo(4f, 4f, 0f, isMoreThanHalf = false, isPositiveArc = false, 7.2f, 17.2f)
            close()
        }
    }

    val Profile: ImageVector by lazy {
        strokeIcon("Profile") {
            moveTo(15.5f, 8.2f)
            arcTo(3.5f, 3.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8.5f, 8.2f)
            arcTo(3.5f, 3.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15.5f, 8.2f)
            close()
            moveTo(5.2f, 19.5f)
            arcTo(6.8f, 6.2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 18.8f, 19.5f)
        }
    }

    val WebViewChip: ImageVector by lazy {
        strokeIcon("WebViewChip") {
            moveTo(7f, 7f)
            lineTo(17f, 7f)
            lineTo(17f, 17f)
            lineTo(7f, 17f)
            close()
            moveTo(10f, 4f)
            lineTo(10f, 7f)
            moveTo(14f, 4f)
            lineTo(14f, 7f)
            moveTo(10f, 17f)
            lineTo(10f, 20f)
            moveTo(14f, 17f)
            lineTo(14f, 20f)
            moveTo(4f, 10f)
            lineTo(7f, 10f)
            moveTo(4f, 14f)
            lineTo(7f, 14f)
            moveTo(17f, 10f)
            lineTo(20f, 10f)
            moveTo(17f, 14f)
            lineTo(20f, 14f)
        }
    }

    val Help: ImageVector by lazy {
        strokeIcon("Help") {
            moveTo(20f, 12f)
            arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4f, 12f)
            arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20f, 12f)
            close()
            moveTo(9.4f, 9.4f)
            arcTo(2.6f, 2.4f, 0f, isMoreThanHalf = false, isPositiveArc = true, 14.4f, 10f)
            curveTo(14.4f, 11.4f, 12f, 11.8f, 12f, 13.5f)
            moveTo(12f, 16.4f)
            lineTo(12f, 16.6f)
        }
    }

    val Reader: ImageVector by lazy {
        strokeIcon("Reader") {
            moveTo(5f, 5f)
            lineTo(19f, 5f)
            lineTo(19f, 19f)
            lineTo(5f, 19f)
            close()
            moveTo(8.5f, 9f)
            lineTo(15.5f, 9f)
            moveTo(8.5f, 12.2f)
            lineTo(15.5f, 12.2f)
            moveTo(8.5f, 15.4f)
            lineTo(13f, 15.4f)
        }
    }

    val Share: ImageVector by lazy {
        strokeIcon("Share") {
            moveTo(12f, 15f)
            lineTo(12f, 4.5f)
            moveTo(8f, 8.2f)
            lineTo(12f, 4.2f)
            lineTo(16f, 8.2f)
            moveTo(5.5f, 12.5f)
            lineTo(5.5f, 19.2f)
            lineTo(18.5f, 19.2f)
            lineTo(18.5f, 12.5f)
        }
    }

    val Trash: ImageVector by lazy {
        strokeIcon("Trash") {
            moveTo(4.5f, 7f)
            lineTo(19.5f, 7f)
            moveTo(9.2f, 4.5f)
            lineTo(14.8f, 4.5f)
            moveTo(7f, 7f)
            lineTo(7.8f, 19.5f)
            lineTo(16.2f, 19.5f)
            lineTo(17f, 7f)
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check") {
            moveTo(5.5f, 12.5f)
            lineTo(10f, 17f)
            lineTo(18.5f, 7.5f)
        }
    }

    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight") {
            moveTo(9.5f, 6.5f)
            lineTo(15f, 12f)
            lineTo(9.5f, 17.5f)
        }
    }

    val MediaPlay: ImageVector by lazy {
        strokeIcon("MediaPlay") {
            moveTo(8f, 5.5f)
            lineTo(18.5f, 12f)
            lineTo(8f, 18.5f)
            close()
        }
    }

    val Edit: ImageVector by lazy {
        strokeIcon("Edit") {
            moveTo(15.5f, 5.5f)
            lineTo(18.5f, 8.5f)
            lineTo(8.5f, 18.5f)
            lineTo(5f, 19f)
            lineTo(5.5f, 15.5f)
            close()
        }
    }

    val Copy: ImageVector by lazy {
        strokeIcon("Copy") {
            moveTo(9f, 9f)
            lineTo(19f, 9f)
            lineTo(19f, 19f)
            lineTo(9f, 19f)
            close()
            moveTo(15f, 9f)
            lineTo(15f, 5f)
            lineTo(5f, 5f)
            lineTo(5f, 15f)
            lineTo(9f, 15f)
        }
    }

    val SunMoon: ImageVector by lazy {
        strokeIcon("SunMoon") {
            moveTo(16f, 12f)
            arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8f, 12f)
            arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16f, 12f)
            close()
            moveTo(12f, 3.8f)
            lineTo(12f, 5.5f)
            moveTo(12f, 18.5f)
            lineTo(12f, 20.2f)
            moveTo(3.8f, 12f)
            lineTo(5.5f, 12f)
            moveTo(18.5f, 12f)
            lineTo(20.2f, 12f)
            moveTo(6.4f, 6.4f)
            lineTo(7.6f, 7.6f)
            moveTo(16.4f, 16.4f)
            lineTo(17.6f, 17.6f)
            moveTo(17.6f, 6.4f)
            lineTo(16.4f, 7.6f)
            moveTo(7.6f, 16.4f)
            lineTo(6.4f, 17.6f)
        }
    }

    val MotionWave: ImageVector by lazy {
        strokeIcon("MotionWave") {
            moveTo(4f, 14f)
            curveTo(6.5f, 7f, 9.5f, 7f, 12f, 14f)
            curveTo(14.5f, 19.5f, 17.5f, 19.5f, 20f, 10f)
        }
    }

    val Image: ImageVector by lazy {
        strokeIcon("Image") {
            moveTo(4f, 5.5f)
            lineTo(20f, 5.5f)
            lineTo(20f, 18.5f)
            lineTo(4f, 18.5f)
            close()
            moveTo(9.5f, 9.5f)
            arcTo(1.2f, 1.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 7.1f, 9.5f)
            arcTo(1.2f, 1.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9.5f, 9.5f)
            close()
            moveTo(5.5f, 17f)
            lineTo(10.5f, 12f)
            lineTo(14f, 15.2f)
            lineTo(16.5f, 12.8f)
            lineTo(19f, 17f)
        }
    }

    val Sliders: ImageVector by lazy {
        strokeIcon("Sliders") {
            moveTo(4f, 7f)
            lineTo(20f, 7f)
            moveTo(4f, 12f)
            lineTo(20f, 12f)
            moveTo(4f, 17f)
            lineTo(20f, 17f)
            moveTo(9.5f, 5f)
            lineTo(9.5f, 9f)
            moveTo(15.5f, 10f)
            lineTo(15.5f, 14f)
            moveTo(10.5f, 15f)
            lineTo(10.5f, 19f)
        }
    }

    val FileDoc: ImageVector by lazy {
        strokeIcon("FileDoc") {
            moveTo(6f, 4f)
            lineTo(14f, 4f)
            lineTo(18f, 8f)
            lineTo(18f, 20f)
            lineTo(6f, 20f)
            close()
            moveTo(14f, 4f)
            lineTo(14f, 8f)
            lineTo(18f, 8f)
            moveTo(9f, 12.5f)
            lineTo(15f, 12.5f)
            moveTo(9f, 15.8f)
            lineTo(13.2f, 15.8f)
        }
    }

    val Archive: ImageVector by lazy {
        strokeIcon("Archive") {
            moveTo(4.5f, 6.5f)
            lineTo(19.5f, 6.5f)
            lineTo(19.5f, 10f)
            lineTo(4.5f, 10f)
            close()
            moveTo(6f, 10f)
            lineTo(18f, 10f)
            lineTo(18f, 19f)
            lineTo(6f, 19f)
            close()
            moveTo(10f, 13.5f)
            lineTo(14f, 13.5f)
        }
    }

    private fun strokeIcon(
        name: String,
        block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.85f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathFillType = PathFillType.NonZero,
        pathBuilder = block,
    ).build()

    private fun fillIcon(
        name: String,
        block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).path(
        fill = SolidColor(Color.Black),
        pathFillType = PathFillType.NonZero,
        pathBuilder = block,
    ).build()
}
