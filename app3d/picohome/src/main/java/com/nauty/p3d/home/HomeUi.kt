package com.nauty.p3d.home

import kotlinx.coroutines.launch
import android.graphics.Bitmap
import android.os.Bundle
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

/** Where one can be in the app, as the tab bar over the window has it. */
enum class HomeTab {
    VIDEOS,
    PHOTOS,
    ONLINE,
    STORAGE,
}

/**
 * A folder or a file on a page.
 *
 * @param key tells it from the others, also from one visit to the next
 * @param pinned whether it is kept on top, or null for things that cannot be
 * @param badge a short mark on the picture, such as "3D"
 * @param source the app's own object, for [HomeUi.Host.picture]
 */
class HomeItem(
    @JvmField val key: String,
    @JvmField val title: String,
    @JvmField val detail: String,
    @JvmField val folder: Boolean,
    @JvmField val photo: Boolean,
    @JvmField val pinned: Boolean?,
    @JvmField val badge: String,
    @JvmField val source: Any?,
)

/** Something left half watched. [progress] is 0 to 1, or below 0 when it has none. */
class HomeRecent(
    @JvmField val item: HomeItem,
    @JvmField val progress: Float,
    @JvmField val ready: Boolean,
)

/** One line to fill in. */
class HomeField(
    @JvmField val hint: String,
    @JvmField val value: String,
    @JvmField val secret: Boolean,
    @JvmField val address: Boolean,
)

/**
 * What the app's first window shows. The app fills it in from Java, on the main thread, and hears
 * through [Host] what the viewer picks.
 */
class HomeUi internal constructor(private val activity: HomeActivity) {
    internal val tvTrial = activity.packageName == "com.nauty.p3d.pico.trial"

    /** Starts Kodi and takes it to [service]'s add-on; says how far that got. */
    internal fun openInKodi(service: Kodi.Service, scope: kotlinx.coroutines.CoroutineScope) {
        if (!Kodi.start(activity)) {
            say(activity.getString(R.string.kodi_missing))
            return
        }
        scope.launch {
            val shown = Kodi.goTo(service)
            say(activity.getString(if (shown) R.string.kodi_opened else R.string.kodi_not_moved, service.title))
        }
    }
    interface Host {
        fun onTab(tab: HomeTab)

        fun onOpen(index: Int)

        fun onPin(index: Int)

        fun onBack()

        fun onRecent(index: Int)

        fun onForgetRecent(index: Int)

        /** Play an address without the browser. */
        fun onPlayLink()

        fun onShares()

        fun onMediaServers()

        fun onDrive()

        fun onEjectDrive()

        /** The picture for an item, or null. Called on a background thread. */
        fun picture(source: Any): Bitmap?
    }

    fun interface Choice {
        fun onChosen(index: Int)
    }

    fun interface Answer {
        fun onAnswered(values: Array<String>, checked: Boolean)
    }

    var host: Host? = null

    internal val web = WebPlayer(activity, ::say)

    internal var tab by mutableStateOf(HomeTab.VIDEOS)
        private set

    internal var title by mutableStateOf("")
        private set

    internal var subtitle by mutableStateOf("")
        private set

    internal var canGoBack by mutableStateOf(false)
        private set

    /** The storage tab shows the inside of a drive and not the list of places. */
    internal var insideDrive by mutableStateOf(false)
        private set

    internal var driveAttached by mutableStateOf(false)
        private set

    internal var items by mutableStateOf<List<HomeItem>>(emptyList())
        private set

    internal var emptyText by mutableStateOf("")
        private set

    internal var recents by mutableStateOf<List<HomeRecent>>(emptyList())
        private set

    /** Bumped when another place is shown, which starts at its top. */
    internal var place by mutableIntStateOf(0)
        private set

    internal var wantedRow by mutableIntStateOf(-1)

    internal var dialog by mutableStateOf<HomeDialog?>(null)

    internal var message by mutableStateOf<String?>(null)

    internal var messageCount by mutableIntStateOf(0)
        private set

    fun showTab(tab: HomeTab) {
        if (this.tab == tab) return
        if (this.tab == HomeTab.ONLINE) web.pause()
        this.tab = tab
        if (tab == HomeTab.ONLINE) web.resume()
    }

    fun showPlace(title: String, subtitle: String, canGoBack: Boolean, insideDrive: Boolean) {
        this.title = title
        this.subtitle = subtitle
        this.canGoBack = canGoBack
        this.insideDrive = insideDrive
    }

    /** @param samePlace the list was read again, and the viewer stays where they are in it */
    fun showItems(items: List<HomeItem>, emptyText: String, samePlace: Boolean) {
        this.items = items
        this.emptyText = emptyText
        if (!samePlace) {
            wantedRow = -1
            place++
        }
    }

    /** Brings a row into view if it is not. */
    fun showRow(index: Int) {
        wantedRow = index
    }

    fun showRecents(recents: List<HomeRecent>) {
        this.recents = recents
    }

    fun showDrive(attached: Boolean) {
        driveAttached = attached
    }

    fun say(text: String) {
        message = text
        messageCount++
    }

    /** Lets the viewer pick one of [options]. */
    fun choose(title: String, options: List<String>, choice: Choice) {
        dialog = HomeDialog(title, "", options, choice, emptyList(), null, false, null, null)
    }

    /** Asks for [fields], for a yes ([fields] empty), or for both with a switch. */
    fun ask(
        title: String,
        message: String,
        fields: List<HomeField>,
        switchLabel: String?,
        switchOn: Boolean,
        confirm: String,
        answer: Answer,
    ) {
        dialog = HomeDialog(title, message, emptyList(), null, fields, switchLabel, switchOn, confirm, answer)
    }

    /** Opens a page in the Online tab. */
    fun openPage(address: String) {
        showTab(HomeTab.ONLINE)
        web.open(address)
    }

    /** Back inside the web, if the web is what is in sight. */
    fun webBack(): Boolean {
        if (dialog != null) {
            dialog = null
            return true
        }
        if (tab != HomeTab.ONLINE || web.page == null) return false
        when {
            web.screen != null -> web.leaveScreen()
            web.canGoBack -> web.goBack()
            else -> web.close()
        }
        return true
    }

    internal val pictures =
        object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }

    internal var cards by mutableStateOf(true)
        private set

    internal fun loadLooks() {
        cards = activity.getSharedPreferences(PREFS, 0).getBoolean(KEY_CARDS, true)
    }

    internal fun toggleCards() {
        cards = !cards
        activity.getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_CARDS, cards).apply()
    }

    private companion object {
        const val PREFS = "home"
        const val KEY_CARDS = "cards"
    }
}

internal class HomeDialog(
    val title: String,
    val message: String,
    val options: List<String>,
    val choice: HomeUi.Choice?,
    val fields: List<HomeField>,
    val switchLabel: String?,
    val switchOn: Boolean,
    val confirm: String?,
    val answer: HomeUi.Answer?,
)

/** The activity of the app's first window. What it shows is [home]; it must not set a view. */
abstract class HomeActivity : SpatialLaunchActivity() {
    val home: HomeUi by lazy { HomeUi(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        home.loadLooks()
        super.onCreate(savedInstanceState)
    }

    override fun onStart() {
        super.onStart()
        if (home.tab == HomeTab.ONLINE) home.web.resume()
    }

    override fun onStop() {
        super.onStop()
        home.web.pause()
    }

    override fun onDestroy() {
        home.web.destroy()
        super.onDestroy()
    }
}
