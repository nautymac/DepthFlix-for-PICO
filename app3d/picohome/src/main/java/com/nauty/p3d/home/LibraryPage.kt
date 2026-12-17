package com.nauty.p3d.home

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButton
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.pico.spatial.ui.design.ListItem
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TitleAlignment
import com.pico.spatial.ui.design.TitleBar
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What PICO's guide leaves around a page's body under its title bar. */
internal val BODY = PaddingValues(start = 32.dp, end = 32.dp, bottom = 32.dp)
internal val CARD = RoundedCornerShape(24.dp)
private val THUMB = RoundedCornerShape(16.dp)

/** Folders and files: the Videos and Photos tabs, and the inside of a USB drive. */
@Composable
internal fun LibraryPage(home: HomeUi) {
    Column(Modifier.fillMaxSize()) {
        PageTitle(
            home.title,
            home.subtitle,
            onBack = if (home.canGoBack) ({ home.host?.onBack() }) else null,
        ) {
            if (home.insideDrive) {
                SmallIcon(R.drawable.home_eject, stringResource(R.string.home_eject)) { home.host?.onEjectDrive() }
            }
            SmallIcon(
                if (home.cards) R.drawable.home_rows else R.drawable.home_grid,
                stringResource(if (home.cards) R.string.home_as_list else R.string.home_as_cards),
            ) {
                home.toggleCards()
            }
        }
        // Each place has a scroll position of its own, and a new one starts at the top.
        key(home.place) {
            val state = remember { LazyGridState() }
            val first = if (showsRecents(home)) home.recents.size else 0
            BringIntoView(home, state, first)
            LazyVerticalGrid(
                columns = if (home.cards) GridCells.Adaptive(296.dp) else GridCells.Fixed(1),
                state = state,
                contentPadding = BODY,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(if (home.cards) 20.dp else 8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (showsRecents(home)) {
                    itemsIndexed(home.recents, key = { _, r -> "recent:" + r.item.key }, span = { _, _ ->
                        GridItemSpan(maxLineSpan)
                    }) { index, recent ->
                        RecentCard(home, recent, index)
                    }
                }
                if (home.items.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) {
                            Text(
                                home.emptyText,
                                style = PicoTheme.typography.bodyLargeMultiline,
                                color = PicoTheme.colorScheme.labelSecondary,
                            )
                        }
                    }
                }
                itemsIndexed(home.items) { index, item ->
                    if (home.cards) ItemCard(home, item, index) else ItemLine(home, item, index)
                }
            }
        }
    }
}

/** Half-watched films are offered where one starts looking, not inside every folder. */
private fun showsRecents(home: HomeUi) = !home.canGoBack && home.recents.isNotEmpty()

@Composable
private fun BringIntoView(home: HomeUi, state: LazyGridState, before: Int) {
    val wanted = home.wantedRow
    LaunchedEffect(wanted, home.items.size) {
        if (wanted < 0 || wanted >= home.items.size) return@LaunchedEffect
        delay(60)
        val at = wanted + before
        val seen = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }
        val end = state.layoutInfo.viewportEndOffset
        if (seen == null || seen.offset.y < 0 || seen.offset.y + seen.size.height > end) state.scrollToItem(at)
        home.wantedRow = -1
    }
}

/** The bar every page has on top: where one is, the way back, and what can be done with it all. */
@Composable
internal fun PageTitle(
    title: String,
    subtitle: String,
    onBack: (() -> Unit)?,
    actions: @Composable () -> Unit,
) {
    TitleBar(
        modifier = Modifier.fillMaxWidth(),
        titleAlignment = TitleAlignment.Center,
        title = {
            Column {
                Text(title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        style = PicoTheme.typography.bodyMedium,
                        color = PicoTheme.colorScheme.labelTertiary,
                        maxLines = 1,
                    )
                }
            }
        },
        leadingActions =
            if (onBack == null) null
            else ({ SmallIcon(R.drawable.home_back, stringResource(R.string.home_back), onBack) }),
        trailingActions = { actions() },
    )
}

@Composable
internal fun SmallIcon(icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, size = IconButtonDefaults.Small) {
        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(20.dp))
    }
}

/** Without naming [enabled], for calls that end in the click alone. */
@Composable
internal fun SmallIcon(icon: Int, label: String, onClick: () -> Unit) = SmallIcon(icon, label, true, onClick)

@Composable
private fun ItemCard(home: HomeUi, item: HomeItem, index: Int) {
    Column(
        Modifier.fillMaxWidth()
            .clip(CARD)
            .background(PicoTheme.colorScheme.fillTertiary)
            .spatialHoverEffect()
            .clickable { home.host?.onOpen(index) }
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            Cover(home, item, Modifier.fillMaxSize())
            if (item.badge.isNotEmpty()) Badge(item.badge, Modifier.align(Alignment.BottomStart).padding(12.dp))
            item.pinned?.let { pinned ->
                Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { PinButton(home, pinned, index) }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                item.title,
                style = PicoTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            Text(
                // Kept even when empty, so that the cards of a row end at the same height.
                item.detail.ifEmpty { " " },
                style = PicoTheme.typography.bodyMedium,
                color = PicoTheme.colorScheme.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ItemLine(home: HomeUi, item: HomeItem, index: Int) {
    ListItem(
        modifier = Modifier.fillMaxWidth().clickable { home.host?.onOpen(index) },
        leadingContent = {
            Cover(home, item, Modifier.width(96.dp).height(54.dp).clip(RoundedCornerShape(10.dp)))
        },
        headlineContent = { Text(item.title, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
        supportingContent =
            if (item.detail.isEmpty()) null else ({ Text(item.detail, maxLines = 1, overflow = TextOverflow.Ellipsis) }),
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.badge.isNotEmpty()) Badge(item.badge, Modifier.padding(end = 12.dp))
                item.pinned?.let { PinButton(home, it, index) }
            }
        },
    )
}

@Composable
private fun PinButton(home: HomeUi, pinned: Boolean, index: Int) {
    IconButton(
        onClick = { home.host?.onPin(index) },
        size = IconButtonDefaults.Small,
        colors =
            IconButtonDefaults.iconButtonColors(
                containerColor = Color.Black.copy(alpha = .45f),
                contentColor = Color.White,
            ),
    ) {
        Icon(
            painterResource(if (pinned) R.drawable.home_star_on else R.drawable.home_star),
            contentDescription = stringResource(if (pinned) R.string.home_unpin else R.string.home_pin),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier) {
    Text(
        text,
        style = PicoTheme.typography.labelMedium,
        color = Color.White,
        modifier =
            modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = .6f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun RecentCard(home: HomeUi, recent: HomeRecent, index: Int) {
    Row(
        Modifier.fillMaxWidth()
            .clip(CARD)
            .background(PicoTheme.colorScheme.fillTertiary)
            .spatialHoverEffect()
            .clickable { home.host?.onRecent(index) }
            .alpha(if (recent.ready) 1f else .5f)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(home, recent.item, Modifier.width(192.dp).height(108.dp).clip(THUMB))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.home_continue),
                style = PicoTheme.typography.labelMedium,
                color = PicoTheme.colorScheme.labelSecondary,
            )
            Text(
                recent.item.title,
                style = PicoTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            if (recent.item.detail.isNotEmpty()) {
                Text(
                    recent.item.detail,
                    style = PicoTheme.typography.bodyMedium,
                    color = PicoTheme.colorScheme.labelSecondary,
                    maxLines = 1,
                )
            }
            if (recent.progress >= 0f) {
                LinearProgressIndicator(progress = { recent.progress }, modifier = Modifier.width(360.dp))
            }
        }
        SmallIcon(R.drawable.home_close, stringResource(R.string.home_forget)) {
            home.host?.onForgetRecent(index)
        }
    }
}

/** The picture of a file or of a folder's first one, or a sign of what it is until there is one. */
@Composable
private fun Cover(home: HomeUi, item: HomeItem, modifier: Modifier) {
    val picture by
        produceState<Bitmap?>(home.pictures.get(item.key), item.key) {
            value = home.pictures.get(item.key)
            if (value != null) return@produceState
            val source = item.source ?: return@produceState
            val host = home.host ?: return@produceState
            value = withContext(Dispatchers.IO) { host.picture(source) }?.also { home.pictures.put(item.key, it) }
        }
    Box(modifier.background(Color.Black.copy(alpha = .28f)), contentAlignment = Alignment.Center) {
        val shown = picture
        if (shown != null) {
            Image(
                remember(shown) { shown.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                painterResource(
                    when {
                        item.folder -> R.drawable.home_folder
                        item.photo -> R.drawable.home_picture
                        else -> R.drawable.home_film
                    }),
                contentDescription = null,
                tint = PicoTheme.colorScheme.labelTertiary,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}
