package com.app.shadetube.widget

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import com.app.blank.widget.PlayerWidgetSmall
import com.app.blank.widget.PlayerWidgetLarge

// Installed widgets are identified by their original Android component names.
class PlayerWidgetSmallReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PlayerWidgetSmall()
}

class PlayerWidgetLargeReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PlayerWidgetLarge()
}
