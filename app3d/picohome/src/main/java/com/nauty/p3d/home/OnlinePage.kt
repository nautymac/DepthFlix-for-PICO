package com.nauty.p3d.home

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import com.nautymac.picostereo.PicoScreenInside
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.RoundedCornerShape
import com.pico.spatial.ui.design.Switch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.pico.spatial.ui.design.ListItem
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment

private class Site(val name: String, val about: Int, val address: String, val colors: List<Color>)

private val SITES =
    listOf(
        Site(
            "YouTube",
            R.string.home_site_youtube,
            "https://www.youtube.com/",
            listOf(Color(0xFF8C1018), Color(0xFFD32330)),
        ),
        Site(
            "Prime Video",
            R.string.home_site_prime,
            "https://www.primevideo.com/",
            listOf(Color(0xFF0B3A66), Color(0xFF1683C7)),
        ),
    )

/** Where the web begins: the sites worth watching in 3D, and an address for any other. */
@Composable
internal fun OnlinePage(home: HomeUi) {
    Column(Modifier.fillMaxSize()) {
        PageTitle(stringResource(R.string.home_online), "", null) {
            var address by remember { mutableStateOf("") }
            SearchField(
                value = address,
                onValueChange = { address = it },
                onSearch = { home.openPage(it) },
                modifier = Modifier.widthIn(min = 420.dp, max = 560.dp),
                placeholder = { Text(stringResource(R.string.home_address)) },
            )
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(BODY),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (home.tvTrial) KodiShortcuts(home)
            SectionTitle(R.string.home_sites)
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                SITES.forEach { site ->
                    Column(
                        Modifier.weight(1f)
                            .height(220.dp)
                            .clip(CARD)
                            .background(Brush.linearGradient(site.colors))
                            .spatialHoverEffect()
                            .clickable { home.openPage(site.address) }
                            .padding(28.dp),
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        Text(
                            site.name,
                            style = PicoTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            stringResource(site.about),
                            style = PicoTheme.typography.bodyLarge,
                            color = Color.White.copy(alpha = .8f),
                        )
                    }
                }
            }
            SectionTitle(R.string.home_direct)
            Entry(R.drawable.home_link, R.string.home_link, stringResource(R.string.home_link_about)) {
                home.host?.onPlayLink()
            }
            // What was kept with the star in the browser's bar, newest first.
            val favorites = home.web.favorites
            LaunchedEffect(Unit) { favorites.load() }
            if (favorites.all.isNotEmpty()) {
                SectionTitle(R.string.home_favorites)
                favorites.all.forEach { favorite ->
                    ListItem(
                        modifier = Modifier.fillMaxWidth().clickable { home.web.open(favorite.address, favorite.mobile) },
                        leadingContent = {
                            Icon(
                                painterResource(R.drawable.home_star_on),
                                contentDescription = null,
                                tint = PicoTheme.colorScheme.labelPrimary,
                                modifier = Modifier.size(28.dp),
                            )
                        },
                        headlineContent = { Text(favorite.name, maxLines = 1) },
                        supportingContent = {
                            val how = stringResource(if (favorite.mobile) R.string.web_as_phone else R.string.web_as_computer)
                            Text("$how · ${favorite.address}", maxLines = 1)
                        },
                        trailingContent = {
                            SmallIcon(R.drawable.home_close, stringResource(R.string.home_favorite_remove)) {
                                favorites.remove(favorite)
                            }
                        },
                    )
                }
            }
        }
    }
}

/** Where files can come from besides the headset itself. */
@Composable
internal fun StoragePage(home: HomeUi) {
    Column(Modifier.fillMaxSize()) {
        PageTitle(stringResource(R.string.home_storage), "", null) {}
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(BODY),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle(R.string.home_on_device)
            Entry(
                R.drawable.home_usb,
                R.string.home_drive,
                stringResource(if (home.driveAttached) R.string.home_drive_about else R.string.home_drive_none),
                enabled = home.driveAttached,
                trailing = {
                    if (home.driveAttached) {
                        SmallIcon(R.drawable.home_eject, stringResource(R.string.home_eject)) {
                            home.host?.onEjectDrive()
                        }
                    }
                },
            ) {
                home.host?.onDrive()
            }
            SectionTitle(R.string.home_network)
            Entry(R.drawable.home_wifi, R.string.home_shares, stringResource(R.string.home_shares_about)) {
                home.host?.onShares()
            }
            Entry(R.drawable.home_cast, R.string.home_servers, stringResource(R.string.home_servers_about)) {
                home.host?.onMediaServers()
            }
        }
    }
}

@Composable
private fun KodiShortcuts(home: HomeUi) {
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<Kodi.Report?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            report = withContext(Dispatchers.IO) { Kodi.report() }
            delay(3_000)
        }
    }
    SectionTitle(R.string.kodi_title)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Kodi.Service.entries.forEach { service ->
            Button(
                modifier = Modifier.weight(1f),
                onClick = { home.openInKodi(service, scope) },
                size = ButtonDefaults.Regular,
            ) { Text(service.title) }
        }
    }
    val now = report
    val status =
        when {
            now == null -> stringResource(R.string.kodi_off)
            !now.playing -> stringResource(R.string.kodi_idle)
            now.width == 0 || now.height == 0 -> stringResource(R.string.kodi_playing_unknown)
            else ->
                stringResource(
                    R.string.kodi_playing,
                    "${now.width}×${now.height}",
                    Kodi.quality(now.width, now.height),
                    now.codec.uppercase(),
                ).trimEnd(' ', '·')
        }
    Column(
        Modifier.fillMaxWidth().clip(CARD).background(PicoTheme.colorScheme.labelSecondary.copy(alpha = .1f))
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(status, style = PicoTheme.typography.titleSmall, color = PicoTheme.colorScheme.labelPrimary)
        Text(stringResource(R.string.kodi_about), style = PicoTheme.typography.bodyLarge,
            color = PicoTheme.colorScheme.labelSecondary)
    }
}

@Composable
private fun SectionTitle(text: Int) {
    Text(
        stringResource(text),
        style = PicoTheme.typography.titleSmall,
        color = PicoTheme.colorScheme.labelSecondary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}

@Composable
private fun Entry(
    icon: Int,
    title: Int,
    about: String,
    enabled: Boolean = true,
    trailing: @Composable () -> Unit = {
        Icon(
            painterResource(R.drawable.home_right),
            contentDescription = null,
            tint = PicoTheme.colorScheme.labelTertiary,
            modifier = Modifier.size(20.dp),
        )
    },
    onClick: () -> Unit,
) {
    ListItem(
        modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else .5f).clickable(enabled = enabled, onClick = onClick),
        leadingContent = {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = PicoTheme.colorScheme.labelPrimary,
                modifier = Modifier.size(28.dp),
            )
        },
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(about) },
        trailingContent = { trailing() },
    )
}

/**
 * The page itself. While its video is on the stereo screen the page is still here, or it would
 * stop playing, but nothing of it is seen.
 */
@Composable
internal fun WebPage(web: WebPlayer, hidden: Boolean) {
    val engine = web.page ?: return
    val view = engine.view
    val inPage = web.inPage
    // With page 3D the page stays in sight: the video's place in it is the stereo picture.
    val gone = hidden && inPage == null
    Column(Modifier.fillMaxSize().alpha(if (gone) 0f else 1f)) {
        if (!gone) WebBar(web)
        Box(
            Modifier.fillMaxWidth().weight(1f).pointerInput(web) {
                // The browser stays live. Release the overlay before the page handles this gesture.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    web.leaveInPage()
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        web.leaveInPage()
                    } while (event.changes.any { it.pressed })
                }
            }
        ) {
            // The two engines' views are not each other's.
            key(engine) {
                AndroidView(
                    factory = {
                        (view.parent as? ViewGroup)?.removeView(view)
                        view
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            val screen = web.screen
            if (inPage != null && screen != null) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    // Kept inside the page: the picture fits itself into what is left.
                    val left = inPage.left.coerceIn(0f, 1f)
                    val top = inPage.top.coerceIn(0f, 1f)
                    val right = (inPage.left + inPage.width).coerceIn(left, 1f)
                    val bottom = (inPage.top + inPage.height).coerceIn(top, 1f)
                    Box(
                        Modifier.offset(maxWidth * left, maxHeight * top)
                            .size(maxWidth * (right - left), maxHeight * (bottom - top))
                    ) {
                        PicoScreenInside(screen)
                    }
                }
            }
        }
    }
}

@Composable
private fun WebBar(web: WebPlayer) {
    var editing by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf(web.url) }
    LaunchedEffect(web.url, editing) { if (!editing) address = web.url }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(88.dp).padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SmallIcon(R.drawable.home_close, stringResource(R.string.web_leave)) { web.close() }
            SmallIcon(R.drawable.home_back, stringResource(R.string.home_back), web.canGoBack) { web.goBack() }
            SmallIcon(R.drawable.home_right, stringResource(R.string.web_forward), web.canGoForward) {
                web.goForward()
            }
            SmallIcon(R.drawable.home_reload, stringResource(R.string.web_reload)) { web.reload() }
            val kept = web.favorites.has(web.url)
            SmallIcon(
                if (kept) R.drawable.home_star_on else R.drawable.home_star,
                stringResource(if (kept) R.string.home_favorite_remove else R.string.home_favorite_add),
                web.url.isNotEmpty(),
            ) {
                web.favorites.toggle(web.url, web.mobile)
            }
            SearchField(
                value = address,
                onValueChange = { address = it },
                onSearch = {
                    web.open(it)
                    // Not clearFocus: the focus would go to the first tab, and the Enter key that
                    // is still down would press it.
                    web.page?.view?.requestFocus()
                },
                modifier = Modifier.weight(1f).onFocusChanged { editing = it.hasFocus },
                placeholder = { Text(stringResource(R.string.home_address)) },
            )
            Button(
                onClick = { web.toggleMobile() },
                size = ButtonDefaults.Regular,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = Color.Transparent,
                        contentColor = PicoTheme.colorScheme.labelSecondary,
                    ),
            ) {
                Text(stringResource(if (web.mobile) R.string.web_as_computer else R.string.web_as_phone))
            }
            // How deep the 2D to 3D goes: the headset's own three steps.
            Button(
                onClick = { web.nextDepth() },
                size = ButtonDefaults.Regular,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = Color.Transparent,
                        contentColor = PicoTheme.colorScheme.labelSecondary,
                    ),
            ) {
                Text(stringResource(R.string.web_depth_short, web.depthName()))
            }
            // Page 3D on or off, right beside the big 3D.
            val pageThreeD = stringResource(R.string.web_page_3d)
            Row(
                Modifier.clip(RoundedCornerShape(50))
                    .clickable { web.togglePageThreeD() }
                    .semantics(mergeDescendants = true) {
                        contentDescription = pageThreeD
                        stateDescription = if (web.pageThreeD) "on" else "off"
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(pageThreeD, style = PicoTheme.typography.bodyLarge)
                Switch(checked = web.pageThreeD, onCheckedChange = { web.togglePageThreeD() })
            }
            Button(
                onClick = { web.watch() },
                size = ButtonDefaults.Regular,
                leadingIcon = {
                    Icon(
                        painterResource(com.nautymac.picostereo.PicoIcons.FULLSCREEN),
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                },
            ) {
                Text(stringResource(R.string.web_watch))
            }
        }
        // Always as high, so that the page does not jump when it has loaded.
        Box(Modifier.fillMaxWidth().height(4.dp)) {
            if (web.progress < 1f) LinearProgressIndicator(progress = { web.progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** White letters with a black edge: nothing behind them, and still to be read on a bright scene. */
@Composable
private fun Caption(text: String) {
    val style = PicoTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center)
    val edge = with(LocalDensity.current) { 4.dp.toPx() }
    Box(Modifier.widthIn(max = 1000.dp).padding(horizontal = 24.dp, vertical = 10.dp)) {
        Text(
            text,
            style = style.copy(drawStyle = Stroke(width = edge, join = StrokeJoin.Round)),
            color = Color.Black,
            modifier = Modifier.clearAndSetSemantics {},
        )
        Text(text, style = style, color = Color.White)
    }
}

/**
 * What the site puts over its video and the stereo screen does not have: the subtitles and the
 * button that skips the intro. They hang in front of the picture's lower edge.
 */
@Composable
internal fun WebOverPicture(web: WebPlayer) {
    if (web.caption.isNotEmpty()) {
        Augment(
            anchor = NormalizedPoint3D.BottomFront,
            alignment = AugmentContentAlignment.BottomCenter,
            offset = DpOffset3D(0.dp, (-56).dp, 60.dp),
            enableMaterialBackground = false,
            focusable = false,
        ) {
            Caption(web.caption)
        }
    }
    if (web.skip.isNotEmpty()) {
        Augment(
            anchor = NormalizedPoint3D.RightFront,
            alignment = AugmentContentAlignment.CenterRight,
            offset = DpOffset3D((-48).dp, 180.dp, 60.dp),
            cornerRadius = 28.dp,
            focusable = false,
        ) {
            Button(onClick = { web.skipIntro() }, size = ButtonDefaults.Regular) { Text(web.skip) }
        }
    }
}
