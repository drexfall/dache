package dev.dache.app.boards

import androidx.compose.ui.input.pointer.PointerIcon

/** The pointer over a selected widget's right edge: it resizes sideways. */
internal expect val ResizeWidthCursor: PointerIcon

/** The pointer over a selected widget's bottom edge: it resizes up and down. */
internal expect val ResizeHeightCursor: PointerIcon

/** The pointer over a selected widget's bottom-right corner: it resizes both ways. */
internal expect val ResizeCornerCursor: PointerIcon
