package com.twentygx.tgxcode.ui.sessions

import androidx.compose.material.icons.materialIcon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Material's archive and unarchive glyphs. They live in `material-icons-extended`,
 * which is several megabytes of icons for the sake of two, so they are drawn here
 * from their path data instead.
 */
internal val ArchiveIcon: ImageVector by lazy {
    materialIcon("Archive") {
        addPath(
            addPathNodes(
                "M20.54,5.23l-1.39,-1.68C18.88,3.21 18.47,3 18,3H6c-0.47,0 -0.88,0.21 -1.16,0.55L3.46,5.23C3.17,5.57 3,6.02 3,6.5V19c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V6.5c0,-0.48 -0.17,-0.93 -0.46,-1.27zM12,17.5L6.5,12H10v-2h4v2h3.5L12,17.5zM5.12,5l0.81,-1h12l0.94,1H5.12z",
            ),
            fill = SolidColor(Color.Black),
        )
    }
}

internal val UnarchiveIcon: ImageVector by lazy {
    materialIcon("Unarchive") {
        addPath(
            addPathNodes(
                "M20.55,5.22l-1.39,-1.68C18.88,3.21 18.47,3 18,3H6c-0.47,0 -0.88,0.21 -1.15,0.55L3.46,5.22C3.17,5.57 3,6.01 3,6.5V19c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2V6.5c0,-0.49 -0.17,-0.93 -0.45,-1.28zM12,9.5l5.5,5.5H14v2h-4v-2H6.5L12,9.5zM5.12,5l0.82,-1h12l0.93,1H5.12z",
            ),
            fill = SolidColor(Color.Black),
        )
    }
}
