package dev.dache.app.boards

import androidx.compose.ui.input.pointer.PointerIcon
import java.awt.Cursor

internal actual val ResizeWidthCursor: PointerIcon = PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR))

internal actual val ResizeHeightCursor: PointerIcon = PointerIcon(Cursor(Cursor.S_RESIZE_CURSOR))

internal actual val ResizeCornerCursor: PointerIcon = PointerIcon(Cursor(Cursor.SE_RESIZE_CURSOR))
