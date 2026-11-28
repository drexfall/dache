package dev.dache.app.boards

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// Material icons (Apache 2.0) the core icon set leaves out, drawn from their 24dp paths.

/** A floppy disk: save. */
internal val SaveIcon: ImageVector by lazy {
    materialIcon(
        "Save",
        "M17,3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2V7l-4,-4zM12,19c-1.66,0 -3,-1.34 " +
            "-3,-3s1.34,-3 3,-3 3,1.34 3,3 -1.34,3 -3,3zM15,9H5V5h10v4z",
    )
}

/** An arrow down onto a line: download. */
internal val DownloadIcon: ImageVector by lazy {
    materialIcon("Download", "M5,20h14v-2H5V20zM19,9h-4V3H9v6H5l7,7L19,9z")
}

/** An arrow up off a line: upload, here bringing a file in. */
internal val UploadIcon: ImageVector by lazy {
    materialIcon("Upload", "M5,20h14v-2H5V20zM5,10h4v6h6v-6h4l-7,-7L5,10z")
}

private fun materialIcon(
    name: String,
    path: String,
): ImageVector =
    ImageVector
        .Builder(name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.Black))
        .build()
