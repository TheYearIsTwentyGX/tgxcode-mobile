package com.twentygx.tgxcode.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The Phone installs shortcut's icon: the APK file icon (the Android robot's head on a
 * body), redrawn flat and single-colour on Material's 24dp grid so it sits with
 * Schedules, History and Settings beside it. The dialer icon it replaces said "phone
 * call", which is not what the button opens.
 *
 * Two shapes, picked by [PhoneInstallRules.apksWaiting]:
 * - [ApkIcon]: the body carries the original's diagonal fold. Nothing waiting.
 * - [ApkWaitingIcon]: a plain body. A downloaded APK is waiting to be installed.
 *
 * Tinted by `Icon` like any Material icon; the black here is only a placeholder.
 */
object ApkIcons {

    private const val HEAD =
        "M4,11 A8,7 0 0 1 20,11 Z " +
            "M8.5,6.95 a1.3,1.3 0 1 0 0.001,0 Z M15.5,6.95 a1.3,1.3 0 1 0 0.001,0 Z"

    private const val ANTENNAE =
        "M9.19,5.62 L7.09,2.42 A0.7,0.7 0 0 0 5.91,3.18 L8.01,6.38 A0.7,0.7 0 0 0 9.19,5.62 Z " +
            "M15.99,6.38 L18.09,3.18 A0.7,0.7 0 0 0 16.91,2.42 L14.81,5.62 A0.7,0.7 0 0 0 15.99,6.38 Z"

    /** The body in two pieces, split by the fold that runs down from its top-left corner. */
    private const val FOLDED_BODY =
        "M4,12.6 L4,18.5 Q4,20.5 6,20.5 L11.9,20.5 Z " +
            "M4.6,12 L20,12 L20,18.5 Q20,20.5 18,20.5 L13.1,20.5 Z"

    private const val PLAIN_BODY = "M4,12 L20,12 L20,18.5 Q20,20.5 18,20.5 L6,20.5 Q4,20.5 4,18.5 Z"

    val ApkIcon: ImageVector by lazy { build("Apk", FOLDED_BODY) }
    val ApkWaitingIcon: ImageVector by lazy { build("ApkWaiting", PLAIN_BODY) }

    private fun build(name: String, body: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            // Even-odd so the eyes are holes in the head.
            listOf(HEAD, ANTENNAE, body).forEach {
                addPath(addPathNodes(it), fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd)
            }
        }.build()
}
