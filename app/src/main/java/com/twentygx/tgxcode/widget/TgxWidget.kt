package com.twentygx.tgxcode.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.color.ColorProvider
import com.twentygx.tgxcode.ui.theme.Paper
import com.twentygx.tgxcode.MainActivity
import com.twentygx.tgxcode.R

/**
 * The home-screen glance: what needs you, and what is working.
 *
 * Reads the last [WidgetSnapshot] from disk rather than from the repository, so it
 * draws the same in a process that was only started to redraw it.
 */
class TgxWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = WidgetFeeder.snapshot(context)
        // Read once per draw; the feeder's own clock decides whether anyone is watching.
        val stale = needsRefresh(WidgetFeeder.vouchedAt, System.currentTimeMillis())
        provideContent { Content(context, snapshot, stale) }
    }

    @Composable
    private fun Content(context: Context, snapshot: WidgetSnapshot?, stale: Boolean) {
        val open = actionStartActivity(Intent(context, MainActivity::class.java))
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ImageProvider(R.drawable.widget_background))
                .padding(14.dp)
                .clickable(open),
        ) {
            if (snapshot == null) {
                Empty()
            } else {
                Body(context, snapshot, stale)
            }
        }
    }

    @Composable
    private fun Empty() {
        Text(
            "TGXCode",
            style = TextStyle(color = WidgetInk.Blue, fontSize = 12.sp, fontWeight = FontWeight.Medium),
        )
        Spacer(GlanceModifier.height(6.dp))
        Text(
            "Open the app to connect.",
            style = TextStyle(color = WidgetInk.Text2, fontSize = 14.sp),
        )
    }

    @Composable
    private fun Body(context: Context, snapshot: WidgetSnapshot, stale: Boolean) {
        val model = snapshot.model

        // The headline opens the Sessions tab, where the needs-you cards are.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = GlanceModifier.fillMaxWidth().clickable(deepLink(context, "tgxcode://sessions")),
        ) {
            Text(
                "${model.needs}",
                style = TextStyle(
                    color = if (model.needs > 0) WidgetInk.Yellow else WidgetInk.Text3,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
            Spacer(GlanceModifier.width(10.dp))
            Text(
                needsCaption(model.needs),
                style = TextStyle(color = WidgetInk.TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium),
            )
        }

        if (model.rows.isNotEmpty()) {
            Spacer(GlanceModifier.height(6.dp))
            for (row in model.rows) {
                Column(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clickable(deepLink(context, "tgxcode://session/${row.sessionId}")),
                ) {
                    Text(
                        row.title,
                        maxLines = 1,
                        style = TextStyle(color = WidgetInk.TextHi, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    )
                    Text(
                        row.activity,
                        maxLines = 1,
                        style = TextStyle(color = WidgetInk.Text3, fontSize = 12.sp),
                    )
                }
            }
            if (model.more > 0) {
                Text(
                    "+${model.more} more",
                    style = TextStyle(color = WidgetInk.Text3, fontSize = 11.sp),
                )
            }
        }

        Spacer(GlanceModifier.height(8.dp))
        Text(
            if (stale) "${updatedLabel(snapshot.at)} · open the app to refresh" else updatedLabel(snapshot.at),
            maxLines = 1,
            style = TextStyle(color = if (stale) WidgetInk.Yellow else WidgetInk.Text3, fontSize = 11.sp),
        )
    }

    private fun deepLink(context: Context, uri: String): Action =
        actionStartActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setClass(context, MainActivity::class.java),
        )
}

class TgxWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TgxWidget()
}

/**
 * The widget's text colours, Paper by day and the dark palette by night. A launcher
 * draws the widget in the *phone's* light or dark, not the app's — the app's own theme
 * setting never reaches the home screen — so these follow the system, which is what
 * Glance's day/night provider does. The ground does the same through
 * `@color/widget_ground` and its `values-night` twin.
 */
private object WidgetInk {
    val Blue = ColorProvider(day = Paper.Blue, night = com.twentygx.tgxcode.ui.theme.Blue)
    val TextHi = ColorProvider(day = Paper.TextHi, night = com.twentygx.tgxcode.ui.theme.TextHi)
    val Text2 = ColorProvider(day = Paper.Text2, night = com.twentygx.tgxcode.ui.theme.Text2)
    val Text3 = ColorProvider(day = Paper.Text3, night = com.twentygx.tgxcode.ui.theme.Text3)
    val Yellow = ColorProvider(day = Paper.Yellow, night = com.twentygx.tgxcode.ui.theme.Yellow)
}
