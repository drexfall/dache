package dev.dache.app.boards

import androidx.compose.ui.input.pointer.PointerIcon
import android.view.PointerIcon as AndroidPointerIcon

internal actual val ResizeWidthCursor: PointerIcon = PointerIcon(AndroidPointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW)

internal actual val ResizeHeightCursor: PointerIcon = PointerIcon(AndroidPointerIcon.TYPE_VERTICAL_DOUBLE_ARROW)

internal actual val ResizeCornerCursor: PointerIcon =
    PointerIcon(AndroidPointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW)
