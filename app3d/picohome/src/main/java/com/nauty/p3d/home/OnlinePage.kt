package com.nauty.p3d.home

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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

/** Stands for the address of the country that was chosen ([PrimeRegion]). */
private const val PRIME = "prime"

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
            PRIME,
            listOf(Color(0xFF0B3A66), Color(0xFF1683C7)),
        ),
        Site(
            "Netflix",
            R.string.home_site_netflix,
            "https://www.netflix.com/",
            listOf(Color(0xFF1B1B1B), Color(0xFF5E0B10)),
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
            SectionTitle(R.string.home_sites)
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                val context = LocalContext.current
                var region by remember { mutableStateOf(PrimeRegion.saved(context)) }
                val regionTitle = stringResource(R.string.prime_region)
                val regions = PrimeRegion.entries.map { stringResource(it.label) }
                val chooseRegion = {
                    home.choose(regionTitle, regions) { index ->
                        val chosen = PrimeRegion.entries[index]
                        PrimeRegion.save(context, chosen)
                        region = chosen
                        home.openPage(chosen.address)
                    }
                }
                SITES.forEach { site ->
                    val prime = site.address == PRIME
                    Column(
                        Modifier.weight(1f)
                            .height(220.dp)
                            .clip(CARD)
                            .background(Brush.linearGradient(site.colors))
                            .spatialHoverEffect()
                            .clickable {
                                if (!prime) home.openPage(site.address)
                                else region?.let { home.openPage(it.address) } ?: chooseRegion()
                            }
                            .padding(28.dp),
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        region?.takeIf { prime }?.let { chosen ->
                            Button(
                                onClick = chooseRegion,
                                size = ButtonDefaults.Regular,
                                colors =
                                    ButtonDefaults.buttonColors(
                                        containerColor = Color.Black.copy(alpha = .25f),
                                        contentColor = Color.White,
                                    ),
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Text(regions[chosen.ordinal], maxLines = 1)
                            }
                            Spacer(Modifier.weight(1f))
                        }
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
    Column(Modifier.fillMaxSize().alpha(if (hidden) 0f else 1f)) {
        if (!hidden) WebBar(web)
        // The two engines' views are not each other's.
        key(engine) {
            AndroidView(
                factory = {
                    (view.parent as? ViewGroup)?.removeView(view)
                    view
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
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
            Button(
                onClick = { web.watch() },
                size = ButtonDefaults.Regular,
                leadingIcon = {
                    Icon(
                        painterResource(com.nautymac.picostereo.PicoIcons.STEREO),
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
            cornerRadius = 16.dp,
            focusable = false,
        ) {
            Text(
                web.caption,
                style = PicoTheme.typography.headlineMedium,
                color = Color.White,
                textAlign = TextAlign.Center,
                // The glass alone is as bright as the room behind it.
                modifier =
                    Modifier.background(Color.Black.copy(alpha = .62f))
                        .widthIn(max = 1000.dp)
                        .padding(horizontal = 24.dp, vertical = 10.dp),
            )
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
