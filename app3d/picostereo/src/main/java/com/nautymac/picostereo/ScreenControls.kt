package com.nautymac.picostereo

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButton
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.ListItem
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import kotlinx.coroutines.delay
import java.util.Locale

private const val BAR_HIDE_MS = 8_000L
private const val MESSAGE_MS = 4_000L

/** Room for "123 / 4567" and a name of some twenty letters. */
private val TEXT_WIDTH = 340.dp

/** Held this long, a button starts to repeat; then one more after each of the other two. */
private const val HOLD_MS = 450L
private const val REPEAT_STEP_MS = 90L
private const val REPEAT_JUMP_MS = 450L

/**
 * Everything the viewer uses while watching, hung around the edges of the picture: the bar
 * under it, the panel beside it, and short messages over its top edge.
 *
 * None of it is inside the window. The picture is a panel of its own floating just in front of
 * the window, so anything drawn in the window would be behind the picture.
 */
@Composable
internal fun ScreenControls(screen: PicoScreen) {
    val panel = screen.panel
    LaunchedEffect(screen.barShown, screen.barUses, screen.barHeld, panel, screen.barMode) {
        if (screen.barShown && !screen.barHeld && panel == null) {
            delay(BAR_HIDE_MS)
            screen.barShown = false
        }
    }
    when {
        screen.barMode == PicoScreen.BAR_NONE -> Unit
        screen.barShown || panel != null -> Bar(screen)
        screen.barMode == PicoScreen.BAR_HANDLE -> Handle(screen)
    }
    if (panel != null) SidePanel(screen, panel)
    Messages(screen)
    screen.info?.let { Info(it) }
}

@Composable
private fun UnderPicture(content: @Composable RowScope.() -> Unit) {
    Augment(
        anchor = NormalizedPoint3D.BottomFront,
        alignment = AugmentContentAlignment.TopCenter,
        offset = DpOffset3D(0.dp, 20.dp, 0.dp),
        cornerRadius = 36.dp,
        // Pinches still land. The focus stays with the screen window, which is where keys, a
        // gamepad and the on-screen keyboard are passed on from.
        focusable = false,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** What is left of a folded bar. It stays in sight: nothing else can bring the bar back. */
@Composable
private fun Handle(screen: PicoScreen) {
    UnderPicture {
        BarButton(
            PicoButton(PicoIcons.MENU, stringResource(R.string.picostereo_menu), true, { screen.toggleBar() })
        )
    }
}

@Composable
private fun Bar(screen: PicoScreen) {
    UnderPicture {
        screen.barLeading.forEach { BarButton(it) { screen.barUses++ } }
        val text = screen.timeText
        if (screen.durationMs > 0) {
            Timeline(screen)
        } else if (text != null) {
            // Always as wide: the buttons on both sides must not move from one picture to the next.
            Text(
                text = text,
                style = PicoTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                maxLines = 1,
                // The start has the count, the end the number most cameras put in a name.
                overflow = TextOverflow.MiddleEllipsis,
                modifier = Modifier.width(TEXT_WIDTH),
            )
        }
        screen.barTrailing.forEach { BarButton(it) { screen.barUses++ } }
    }
}

@Composable
private fun BarButton(button: PicoButton, used: () -> Unit = {}) {
    val foreground =
        if (button.selected) PicoTheme.colorScheme.labelPrimaryLight else PicoTheme.colorScheme.labelPrimary
    val background = if (button.selected) PicoTheme.colorScheme.interaction else Color.Transparent
    val click = {
        used()
        button.onClick.run()
    }
    if (button.showLabel) {
        Button(
            onClick = click,
            size = ButtonDefaults.Regular,
            colors = ButtonDefaults.buttonColors(containerColor = background, contentColor = foreground),
            leadingIcon = {
                Icon(painterResource(button.icon), contentDescription = null, modifier = Modifier.size(24.dp))
            },
        ) {
            Text(button.label)
        }
    } else {
        val hold = if (button.repeats) rememberHold(REPEAT_JUMP_MS, click) else null
        IconButton(
            onClick = { hold?.click() ?: click() },
            modifier = hold?.modifier ?: Modifier,
            size = IconButtonDefaults.Regular,
            colors =
                IconButtonDefaults.iconButtonColors(containerColor = background, contentColor = foreground),
        ) {
            Icon(painterResource(button.icon), contentDescription = button.label, modifier = Modifier.size(28.dp))
        }
    }
}

/** A button that repeats while it is held: [modifier] goes on it, [click] is its click. */
private class Hold(val modifier: Modifier, private val act: () -> Unit) {
    /** The held button has already done its work, so letting go of it is not one more click. */
    var repeated = false

    fun click() {
        if (repeated) repeated = false else act()
    }
}

@Composable
private fun rememberHold(everyMs: Long, action: () -> Unit): Hold {
    val current by rememberUpdatedState(action)
    var held by remember { mutableStateOf(false) }
    val hold = remember {
        lateinit var made: Hold
        val watch =
            Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    made.repeated = false
                    held = true
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.any { it.pressed })
                    } finally {
                        held = false
                    }
                }
            }
        made = Hold(watch) { current() }
        made
    }
    LaunchedEffect(held) {
        if (!held) return@LaunchedEffect
        delay(HOLD_MS)
        hold.repeated = true
        while (true) {
            current()
            delay(everyMs)
        }
    }
    return hold
}

@Composable
private fun Timeline(screen: PicoScreen) {
    // While it is dragged the slider follows the hand, not the playback.
    var dragged by remember { mutableStateOf<Float?>(null) }
    val duration = screen.durationMs.toFloat()
    val shown = (dragged ?: screen.positionMs.toFloat()).coerceIn(0f, duration)
    // From the length, so that the bar does not grow when the first hour is over.
    val clockWidth = if (screen.durationMs >= 3_600_000L) 92.dp else 64.dp
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 8.dp),
    ) {
        Text(
            text = clock(shown.toLong()),
            style = PicoTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(clockWidth),
        )
        Slider(
            value = shown,
            onValueChange = {
                dragged = it
                screen.barUses++
            },
            onValueChangeFinished = {
                dragged?.let { screen.seekListener?.onSeek(it.toLong()) }
                dragged = null
            },
            enabled = screen.seekListener != null,
            valueRange = 0f..duration,
            modifier = Modifier.width(420.dp),
        )
        Text(
            text = clock(screen.durationMs),
            style = PicoTheme.typography.bodyMedium,
            maxLines = 1,
            modifier = Modifier.width(clockWidth),
        )
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
    else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
}

/**
 * The panel stands inside the window, where the picture has left room for it (see
 * [PictureArea]). Over the picture it would be hard to pick from by eye: the gaze wanders a
 * little, and past the panel's edge it would be on the picture. Outside the window it would be
 * out of sight, because the window already fills most of what one sees without turning the head.
 */
@Composable
private fun SidePanel(screen: PicoScreen, panel: PicoPanel) {
    Augment(
        anchor = NormalizedPoint3D.RightFront,
        alignment = AugmentContentAlignment.CenterRight,
        offset = DpOffset3D(PictureArea.panelShift(screen.windowWidth), 0.dp, 30.dp),
        cornerRadius = 28.dp,
        focusable = false,
    ) {
        // As tall as the picture beside it, whatever is in it: a panel that grows and shrinks with
        // each page was restless to look at.
        val picture =
            PictureArea.besidePanel(
                screen.windowWidth.value, screen.windowHeight.value, screen.aspect,
                PANEL_SPACE.value, TOGETHER.value)
        val tall = maxOf(picture.height, 360f).dp
        Column(modifier = Modifier.width(PANEL_WIDTH).height(tall).padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                panel.onBack?.let { back ->
                    BarButton(PicoButton(PicoIcons.BACK, stringResource(R.string.picostereo_back), false, back))
                }
                Text(
                    text = panel.title,
                    style = PicoTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                BarButton(
                    PicoButton(PicoIcons.CLOSE, stringResource(R.string.picostereo_close), false, {
                        screen.closePanel()
                    })
                )
            }
            // A new page starts at its top; the same page keeps its place when a value changes.
            key(panel.title) {
                Column(
                    modifier =
                        Modifier.fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    panel.rows.forEach { PanelRow(it) }
                }
            }
        }
    }
}

@Composable
private fun PanelRow(row: PicoRow) {
    when (row.kind) {
        PicoRow.HEADER ->
            Text(
                text = row.label,
                style = PicoTheme.typography.labelLarge,
                color = PicoTheme.colorScheme.labelSecondary,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp),
            )
        PicoRow.TEXT ->
            Text(
                text = row.label,
                style = PicoTheme.typography.bodyMediumMultiline,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        PicoRow.STEPPER -> Stepper(row)
        PicoRow.TABS -> Tabs(row.buttons)
        PicoRow.ITEM ->
            ListItem(
                modifier = Modifier.fillMaxWidth().clickable { row.first?.run() },
                headlineContent = { Text(row.label, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                trailingContent = {
                    Text(row.value, style = PicoTheme.typography.bodyMedium, color = PicoTheme.colorScheme.labelSecondary)
                },
            )
        else ->
            ListItem(
                modifier = Modifier.fillMaxWidth().clickable { row.first?.run() },
                headlineContent = { Text(row.label) },
                supportingContent = if (row.value.isEmpty()) null else ({ Text(row.value) }),
                trailingContent = {
                    when {
                        // The whole line is the target, so the switch only shows the state.
                        row.kind == PicoRow.TOGGLE ->
                            Switch(checked = row.on, onCheckedChange = { row.first?.run() })
                        row.kind == PicoRow.OPTION && row.on ->
                            Icon(
                                painterResource(R.drawable.picostereo_check),
                                contentDescription = null,
                                tint = PicoTheme.colorScheme.labelPrimary,
                                modifier = Modifier.size(24.dp),
                            )
                    }
                },
            )
    }
}

@Composable
private fun Tabs(tabs: List<PicoButton>) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        tabs.forEach { tab ->
            val foreground =
                if (tab.selected) PicoTheme.colorScheme.labelPrimaryLight else PicoTheme.colorScheme.labelPrimary
            val background = if (tab.selected) PicoTheme.colorScheme.interaction else Color.Transparent
            Button(
                onClick = { tab.onClick.run() },
                size = ButtonDefaults.Regular,
                colors = ButtonDefaults.buttonColors(containerColor = background, contentColor = foreground),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(painterResource(tab.icon), contentDescription = null, modifier = Modifier.size(24.dp))
                    Text(tab.label, style = PicoTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Stepper(row: PicoRow) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(row.label, style = PicoTheme.typography.bodyMedium)
            Text(
                text = row.value,
                style = PicoTheme.typography.bodyMedium,
                color = PicoTheme.colorScheme.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        StepButton(R.drawable.picostereo_less, stringResource(R.string.picostereo_less), row.first)
        StepButton(R.drawable.picostereo_more, stringResource(R.string.picostereo_more), row.second)
    }
}

@Composable
private fun StepButton(icon: Int, label: String, action: Runnable?) {
    val hold = rememberHold(REPEAT_STEP_MS) { action?.run() }
    IconButton(onClick = { hold.click() }, modifier = hold.modifier, size = IconButtonDefaults.Regular) {
        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun Messages(screen: PicoScreen) {
    val message = screen.message
    LaunchedEffect(screen.messageCount) {
        if (screen.message != null) {
            val length = screen.message?.length ?: 0
            delay((MESSAGE_MS + (length - 20).coerceAtLeast(0) * 60L).coerceAtMost(10_000L))
            screen.clearMessage()
        }
    }
    val text = message ?: screen.status ?: return
    // Over the top of the picture: subtitles and a PC's taskbar are at the bottom. The depth
    // brings it clear of the picture, which itself floats a little in front of the window.
    Augment(
        anchor = NormalizedPoint3D.TopFront,
        alignment = AugmentContentAlignment.TopCenter,
        offset = DpOffset3D(0.dp, 24.dp, 60.dp),
        cornerRadius = 24.dp,
        focusable = false,
    ) {
        Text(
            text = text,
            style = PicoTheme.typography.bodyMediumMultiline,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 720.dp).padding(horizontal = 24.dp, vertical = 14.dp),
        )
    }
}

@Composable
private fun Info(text: String) {
    Augment(
        anchor = NormalizedPoint3D.TopFront,
        alignment = AugmentContentAlignment.BottomCenter,
        offset = DpOffset3D(0.dp, (-12).dp, 0.dp),
        cornerRadius = 16.dp,
        focusable = false,
    ) {
        Text(
            text = text,
            style = PicoTheme.typography.bodySmall,
            modifier = Modifier.widthIn(max = 1000.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

/** An invisible view in the screen window for the on-screen keyboard to type into. */
@Composable
internal fun KeyboardTarget(screen: PicoScreen) {
    AndroidView(
        factory = { context -> KeyboardView(context, screen) },
        modifier = Modifier.size(1.dp),
    )
}

private class KeyboardView(context: Context, private val screen: PicoScreen) : View(context) {
    init {
        isFocusable = true
        isFocusableInTouchMode = true
        screen.keyboardView = java.lang.ref.WeakReference(this)
    }

    override fun onCheckIsTextEditor() = true

    /** This view may sit in a window of its own, so its keys do not pass the activity. */
    override fun dispatchKeyEvent(event: KeyEvent) =
        screen.dispatchKey(event) || super.dispatchKeyEvent(event)

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        return LiveConnection(this, screen)
    }
}

/** Passes on what is typed while it is being typed; see [LiveText]. */
private class LiveConnection(view: View, private val screen: PicoScreen) :
    BaseInputConnection(view, false) {
    private val live = LiveText(::erase, ::type)

    override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
        live.compose(text.toString())
        return true
    }

    override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
        live.commit(text.toString())
        return true
    }

    override fun finishComposingText(): Boolean {
        live.finish()
        return true
    }

    /** The text already passed on cannot be opened again. */
    override fun setComposingRegion(start: Int, end: Int) = true

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        erase(beforeLength)
        return true
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        erase(beforeLength)
        return true
    }

    /** Enter, delete and the like, and every character that goes as a key press. */
    override fun sendKeyEvent(event: KeyEvent) = screen.dispatchKey(event) || super.sendKeyEvent(event)

    private fun erase(count: Int) {
        if (count <= 0 || screen.dispatchDeleteText(count)) return
        repeat(count) {
            sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
            sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
        }
    }

    /** As text if the app takes text, else as key presses, one character at a time. */
    private fun type(text: String) {
        if (text.isEmpty() || screen.dispatchText(text)) return
        var at = 0
        while (at < text.length) {
            val end = text.offsetByCodePoints(at, 1)
            super.commitText(text.substring(at, end), 1)
            at = end
        }
    }
}
