package app.materialbox.ui.components

import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.data.HomeLayout
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import coil3.compose.AsyncImage

/** One catalog as a row of posters, numbered as a top 10 when [ranked]. */
@Composable
fun MediaRow(row: HomeRow, onOpen: (MediaItem) -> Unit, modifier: Modifier = Modifier, ranked: Boolean = false, onTitle: (() -> Unit)? = null) {
    Column(modifier) {
        RowTitle(row.title, onClick = onTitle)
        if (ranked) Ranked(row.items.distinctBy { it.id }.take(HomeLayout.TOP), onOpen)
        else LazyRow(contentPadding = RowPadding, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(row.items.distinctBy { it.id }, key = { it.id }) { item -> PosterCard(item, onClick = { onOpen(item) }) }
        }
    }
}

private val RowPadding = PaddingValues(horizontal = 16.dp)

@Composable
fun RowTitle(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    if (onClick == null) Text(text, style = MaterialTheme.typography.titleLarge, modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    else Row(modifier.clickable(onClickLabel = "See more", onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A chart: each poster stands in front of its number. */
@Composable
private fun Ranked(items: List<MediaItem>, onOpen: (MediaItem) -> Unit) {
    LazyRow(contentPadding = RowPadding, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(items, key = { _, it -> it.id }) { i, item ->
            Box(
                Modifier
                    .width(if (i == 9) 212.dp else 176.dp)
                    .height(188.dp)
                    .clip(MaterialTheme.shapes.large)
                    .clickable(onClickLabel = "Open number ${i + 1}") { onOpen(item) },
            ) {
                Text(
                    "${i + 1}",
                    style = TextStyle(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        fontFamily = MaterialTheme.typography.displayLarge.fontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 150.sp,
                        lineHeight = 150.sp,
                        letterSpacing = (-12).sp,
                    ),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.align(Alignment.BottomStart).wrapContentWidth(Alignment.Start, unbounded = true).offset(y = 18.dp).clearAndSetSemantics {},
                )
                AsyncImage(
                    model = item.poster,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .aspectRatio(2f / 3f)
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
            }
        }
    }
}
