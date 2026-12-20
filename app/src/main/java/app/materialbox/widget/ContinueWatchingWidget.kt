package app.materialbox.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.materialbox.MainActivity
import app.materialbox.MaterialBoxApp
import app.materialbox.data.WatchEntry
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Home-screen widget: in-progress titles with their progress; tapping one opens its page. */
class ContinueWatchingWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as MaterialBoxApp).container
        val entries = container.library.history.first().take(MAX_ITEMS)
        val images = entries.associate { it.item.id to loadThumb(context, it.item.poster ?: it.item.background) }
        provideContent {
            GlanceTheme { Content(context, entries, images) }
        }
    }

    @Composable
    private fun Content(context: Context, entries: List<WatchEntry>, images: Map<String, Bitmap?>) {
        Column(
            GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp).padding(12.dp),
        ) {
            Text(
                "Continue watching",
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                modifier = GlanceModifier.padding(start = 4.dp, bottom = 8.dp).clickable(actionStartActivity(openIntent(context, null))),
            )
            if (entries.isEmpty()) {
                Text(
                    "Nothing in progress. Titles you start watching show up here.",
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp),
                    modifier = GlanceModifier.padding(4.dp),
                )
                return@Column
            }
            LazyColumn {
                items(entries, itemId = { it.item.id.hashCode().toLong() }) { entry ->
                    Row(
                        GlanceModifier.fillMaxWidth().padding(vertical = 4.dp)
                            .clickable(actionStartActivity(openIntent(context, entry))),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val bmp = images[entry.item.id]
                        Box(GlanceModifier.size(width = 40.dp, height = 60.dp).cornerRadius(8.dp).background(GlanceTheme.colors.surfaceVariant)) {
                            if (bmp != null) {
                                Image(ImageProvider(bmp), contentDescription = null, contentScale = ContentScale.Crop, modifier = GlanceModifier.fillMaxSize())
                            }
                        }
                        Spacer(GlanceModifier.width(12.dp))
                        Column(GlanceModifier.defaultWeight()) {
                            Text(
                                entry.item.title,
                                maxLines = 1,
                                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            )
                            if (entry.episodeLabel.isNotBlank()) {
                                Text(entry.episodeLabel, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
                            }
                            Spacer(GlanceModifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = entry.progress,
                                modifier = GlanceModifier.fillMaxWidth().height(4.dp),
                                color = GlanceTheme.colors.primary,
                                backgroundColor = GlanceTheme.colors.secondaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun loadThumb(context: Context, url: String?): Bitmap? {
        url ?: return null
        return withTimeoutOrNull(5_000) {
            val request = ImageRequest.Builder(context).data(url).size(Size(120, 180)).allowHardware(false).build()
            (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
        }
    }

    companion object {
        private const val MAX_ITEMS = 6
        const val EXTRA_OPEN_ITEM = "app.materialbox.OPEN_ITEM"

        /** Opens the app, or a title's details page when [entry] is given. */
        fun openIntent(context: Context, entry: WatchEntry?): Intent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (entry != null) {
                    // Unique data so each row gets its own PendingIntent.
                    data = "materialbox://open/${android.net.Uri.encode(entry.item.id)}".toUri()
                    putExtra(EXTRA_OPEN_ITEM, kotlinx.serialization.json.Json.encodeToString(app.materialbox.data.model.MediaItem.serializer(), entry.item))
                }
            }

        /** Redraws any placed widgets (after watching something). */
        suspend fun refresh(context: Context) {
            runCatching {
                if (GlanceAppWidgetManager(context).getGlanceIds(ContinueWatchingWidget::class.java).isNotEmpty()) {
                    ContinueWatchingWidget().updateAll(context)
                }
            }
        }
    }
}

class ContinueWatchingReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ContinueWatchingWidget()
}
