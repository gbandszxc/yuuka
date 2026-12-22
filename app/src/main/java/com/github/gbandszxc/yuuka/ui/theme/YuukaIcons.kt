package com.github.gbandszxc.yuuka.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Archive
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CircleQuestionMark
import com.composables.icons.lucide.Cloud
import com.composables.icons.lucide.Code
import com.composables.icons.lucide.CodeXml
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.Database
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.File
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Film
import com.composables.icons.lucide.Expand
import com.composables.icons.lucide.Shrink
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.GripVertical
import com.composables.icons.lucide.HatGlasses
import com.composables.icons.lucide.History
import com.composables.icons.lucide.House
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Menu
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Music
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.PanelBottomClose
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Power
import com.composables.icons.lucide.Puzzle
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.ScanLine
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.SendHorizontal
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Share
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Smartphone
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.SquareArrowOutUpRight
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.SunDim
import com.composables.icons.lucide.Tablet
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Type
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.ZoomOut
import com.composables.icons.lucide.SunMoon
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Undo2
import com.composables.icons.lucide.UserRound
import com.composables.icons.lucide.UserRoundPlus
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.X

object YuukaIcons {
    val TabGrid: ImageVector get() = Lucide.LayoutGrid
    val TabList: ImageVector get() = Lucide.List
    val ReopenTab: ImageVector get() = Lucide.Undo2
    val Back: ImageVector get() = Lucide.ChevronLeft
    val Forward: ImageVector get() = Lucide.ChevronRight
    val Refresh: ImageVector get() = Lucide.RotateCw
    val Close: ImageVector get() = Lucide.X
    val Power: ImageVector get() = Lucide.Power
    val Plus: ImageVector get() = Lucide.Plus
    val Scan: ImageVector get() = Lucide.ScanLine
    val Search: ImageVector get() = Lucide.Search
    val MenuDots: ImageVector get() = Lucide.EllipsisVertical
    val MenuLines: ImageVector get() = Lucide.Menu
    val DragHandle: ImageVector get() = Lucide.GripVertical
    val Home: ImageVector get() = Lucide.House
    val Bookmark: ImageVector get() = Lucide.Bookmark

    val BookmarkFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "BookmarkFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.NonZero,
        ) {
            moveTo(19f, 21f)
            lineTo(12f, 17f)
            lineTo(5f, 21f)
            lineTo(5f, 5f)
            arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 7f, 3f)
            lineTo(17f, 3f)
            arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 19f, 5f)
            close()
        }.build()
    }

    val Bell: ImageVector get() = Lucide.Bell
    val Folder: ImageVector get() = Lucide.Folder
    val NewGroup: ImageVector get() = Lucide.FolderPlus
    val History: ImageVector get() = Lucide.History
    val Download: ImageVector get() = Lucide.Download
    val Script: ImageVector get() = Lucide.CodeXml
    val Plugin: ImageVector get() = Lucide.Puzzle
    val Settings: ImageVector get() = Lucide.Settings
    val Incognito: ImageVector get() = Lucide.HatGlasses
    val Desktop: ImageVector get() = Lucide.Monitor
    val Phone: ImageVector get() = Lucide.Smartphone
    val Tablet: ImageVector get() = Lucide.Tablet
    val Lock: ImageVector get() = Lucide.Lock
    val Globe: ImageVector get() = Lucide.Globe
    val Language: ImageVector get() = Lucide.Languages
    val Shield: ImageVector get() = Lucide.Shield
    val CloudSync: ImageVector get() = Lucide.Cloud
    val Profile: ImageVector get() = Lucide.UserRound
    val Users: ImageVector get() = Lucide.Users
    val UserPlus: ImageVector get() = Lucide.UserRoundPlus
    val WebViewChip: ImageVector get() = Lucide.Cpu
    val Help: ImageVector get() = Lucide.CircleQuestionMark
    val Reader: ImageVector get() = Lucide.BookOpen
    val Share: ImageVector get() = Lucide.Share
    val Trash: ImageVector get() = Lucide.Trash2
    val Check: ImageVector get() = Lucide.Check
    val ChevronDown: ImageVector get() = Lucide.ChevronDown
    val ChevronRight: ImageVector get() = Lucide.ChevronRight
    val MediaPlay: ImageVector get() = Lucide.Play
    val Pause: ImageVector get() = Lucide.Pause
    val Audio: ImageVector get() = Lucide.Music
    val Video: ImageVector get() = Lucide.Film
    val Terminal: ImageVector get() = Lucide.Terminal
    val Crosshair: ImageVector get() = Lucide.Crosshair
    val Database: ImageVector get() = Lucide.Database
    val Network: ImageVector get() = Lucide.Activity
    val Send: ImageVector get() = Lucide.SendHorizontal
    val ExternalLink: ImageVector get() = Lucide.SquareArrowOutUpRight
    val Eye: ImageVector get() = Lucide.Eye
    val Code: ImageVector get() = Lucide.Code
    val Edit: ImageVector get() = Lucide.Pencil
    val Copy: ImageVector get() = Lucide.Copy
    val TextSize: ImageVector get() = Lucide.Type
    val ZoomIn: ImageVector get() = Lucide.ZoomIn
    val ZoomOut: ImageVector get() = Lucide.ZoomOut
    val Sun: ImageVector get() = Lucide.Sun
    val SunDim: ImageVector get() = Lucide.SunDim
    val SunMoon: ImageVector get() = Lucide.SunMoon
    val MotionWave: ImageVector get() = Lucide.Sparkles
    val Ai: ImageVector get() = Lucide.Sparkles
    val Expand: ImageVector get() = Lucide.Expand
    val Shrink: ImageVector get() = Lucide.Shrink
    val PanelBottomClose: ImageVector get() = Lucide.PanelBottomClose
    val Image: ImageVector get() = Lucide.Image
    val Sliders: ImageVector get() = Lucide.SlidersHorizontal
    val FileDoc: ImageVector get() = Lucide.FileText
    val File: ImageVector get() = Lucide.File
    val Archive: ImageVector get() = Lucide.Archive
}
