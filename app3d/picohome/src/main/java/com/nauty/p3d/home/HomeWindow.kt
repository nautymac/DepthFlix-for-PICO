package com.nauty.p3d.home

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nautymac.picostereo.PicoScreen
import com.nautymac.picostereo.PicoScreenInside
import com.nautymac.picostereo.PicoStereo
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.windows.LocalSnackbarHostState
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.TabBar
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.platform.containers.LocalWindowContainerParamsUpdater
import com.pico.spatial.ui.platform.resize.SpatialContainerUtils
import kotlinx.coroutines.delay

/** Registers the app's windows with PICO OS: this one, and the stereo screen's. */
object PicoHome {
    @JvmStatic
    fun install(app: android.app.Application) = install(app, null)

    /** The same, with the activity whose window the stereo picture is to be shown in (PicoHost). */
    @JvmStatic
    fun install(app: android.app.Application, host: Class<out androidx.activity.ComponentActivity>?) =
        PicoStereo.install(app, host, ::homeWindow)
}

private fun homeWindow(scope: SpatialAppScope) =
    with(scope) {
        // Size and looks are in the manifest, with the activity.
        DefaultWindowContainer { HomeWindow() }
    }

private tailrec fun Context.homeActivity(): HomeActivity? =
    when (this) {
        is HomeActivity -> this
        is ContextWrapper -> baseContext.homeActivity()
        else -> null
    }

@Composable
private fun HomeWindow() {
    val context = LocalContext.current
    val home = remember(context) { context.homeActivity() }?.home ?: return
    val screen = home.web.screen
    // A video in 3D where it is on the page: the window stays as it is, tabs and all.
    val inPage = home.web.inPage != null
    WindowLooks(if (inPage) null else screen)
    PicoTheme {
        Messages(home)
        if (screen == null || inPage) Tabs(home)
        Box(Modifier.fillMaxSize()) {
            when {
                home.tab == HomeTab.ONLINE && home.web.page != null -> WebPage(home.web, screen != null)
                home.tab == HomeTab.ONLINE -> OnlinePage(home)
                home.tab == HomeTab.STORAGE && !home.insideDrive -> StoragePage(home)
                else -> LibraryPage(home)
            }
            if (screen != null && !inPage) {
                PicoScreenInside(screen)
                WebOverPicture(home.web)
            }
        }
        home.dialog?.let { HomeDialogWindow(it) { if (home.dialog === it) home.dialog = null } }
    }
}

/**
 * The window is glass with pages on it, or nothing but a picture. The stereo screen gives it the
 * picture's size; afterwards it goes back to the one it had.
 */
@Composable
private fun WindowLooks(screen: PicoScreen?) {
    val context = LocalContext.current
    val updater = LocalWindowContainerParamsUpdater.current
    var pages by remember { mutableStateOf<IntSize?>(null) }
    var settled by remember { mutableStateOf(true) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val now = IntSize(constraints.maxWidth, constraints.maxHeight)
        SideEffect { if (screen == null && settled) pages = now }
    }
    LaunchedEffect(screen != null) {
        if (screen != null) {
            settled = false
            updater.toggleMaterialBackground(false)
        } else if (!settled) {
            updater.toggleMaterialBackground(true)
            pages?.let { SpatialContainerUtils.resizeCurrentWindowContainer(context, it.width, it.height) }
            // Longer than the system takes over it.
            delay(1_000)
            settled = true
        }
    }
}

@Composable
private fun Tabs(home: HomeUi) {
    // A window of its own. With the focus in it, nothing typed would reach the page's fields.
    TabBar(focusable = false) {
        TABS.forEach { tab ->
            val selected = home.tab == tab.tab
            item(
                selected = selected,
                onClick = {
                    home.showTab(tab.tab)
                    home.host?.onTab(tab.tab)
                },
                modifier = Modifier.widthIn(min = 84.dp),
                mainContent = {
                    Icon(
                        painterResource(if (selected) tab.iconOn else tab.icon),
                        contentDescription = stringResource(tab.label),
                        modifier = Modifier.size(24.dp),
                    )
                },
                supportContent = { Text(stringResource(tab.label)) },
            )
        }
    }
}

private class TabLook(val tab: HomeTab, val label: Int, val icon: Int, val iconOn: Int)

private val TABS =
    listOf(
        TabLook(HomeTab.VIDEOS, R.string.home_videos, R.drawable.home_film, R.drawable.home_film_on),
        TabLook(HomeTab.PHOTOS, R.string.home_photos, R.drawable.home_picture, R.drawable.home_picture_on),
        TabLook(HomeTab.ONLINE, R.string.home_online, R.drawable.home_globe, R.drawable.home_globe),
        TabLook(HomeTab.STORAGE, R.string.home_storage, R.drawable.home_folder, R.drawable.home_folder_on),
    )

@Composable
private fun Messages(home: HomeUi) {
    val host = LocalSnackbarHostState.current
    val screen = home.web.screen
    LaunchedEffect(home.messageCount) {
        val text = home.message ?: return@LaunchedEffect
        home.message = null
        // The picture is in front of everything in the window.
        if (screen != null) screen.showMessage(text) else host.show(message = text)
    }
}
