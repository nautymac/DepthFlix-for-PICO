package com.nautymac.picostereo

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.Window
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.VideoComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.SurfaceRenderTexture
import com.pico.spatial.core.ecs.resource.VideoMaterial
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.resize.SpatialContainerUtils
import kotlinx.coroutines.delay

private const val FRONT_OFFSET_METERS = 0.02f

/** How long a released surface is kept alive so a decoder that is still stopping does not hit it. */
private const val RELEASE_DELAY_MS = 400L

/** How long the picture takes to move aside for the panel, and back. */
private const val MOVE_MS = 200

/** [PicoScreen.BAR_HOLD]: a pinch is held when it lasts this long and goes no further than that. */
private const val HOLD_STILL_MS = 600L

/**
 * A pinched hand moves the pointer, and it is never still: on the headset a hold that was meant
 * went 24 dp and more within the time above. One that is meant to move goes much further.
 */
private val HOLD_SLOP = 72.dp

/** How long a short pinch presses, for what looks at a button only now and then, such as a game. */
private const val PRESS_MS = 50L

/** A pinch this close to the panel was probably meant for the panel. */
private val PANEL_MARGIN = 48.dp

private fun dimensionMode(screen: PicoScreen): VideoDimensionMode =
    when {
        screen.converting -> VideoDimensionMode.SIDE_BY_SIDE
        !screen.stereoEnabled -> VideoDimensionMode.MONO
        screen.layout == PicoScreen.LAYOUT_SBS -> VideoDimensionMode.SIDE_BY_SIDE
        screen.layout == PicoScreen.LAYOUT_TB -> VideoDimensionMode.TOP_AND_DOWN
        else -> VideoDimensionMode.MONO
    }

/** The whole content of the screen window: the picture, and what hangs around it. */
@Composable
internal fun ScreenRoot() = ScreenOf(ScreenHub.current)

/**
 * A screen from [PicoStereo.openInside] as the content of the window it is put in. That window
 * takes the picture's shape and the size the viewer likes screens to have, and should have no
 * background of its own; the caller gives it its old looks back afterwards.
 */
@Composable
fun PicoScreenInside(screen: PicoScreen) = ScreenOf(screen)

@Composable
private fun ScreenOf(screen: PicoScreen?) {
    PicoTheme {
        Box(modifier = Modifier.fillMaxSize().backing(screen).picturePointer(screen)) {
            if (screen != null) {
                KeyboardTarget(screen)
                key(screen, screen.generation) { StereoPanel(screen, Modifier.fillMaxSize()) }
            }
        }
        if (screen != null) {
            key(screen) { ScreenControls(screen) }
        }
    }
}

private val BACKING_INSET = 10.dp

/**
 * Black under the picture, which hangs a little in front of it, and nowhere else: seen from the
 * side or with a picture of another shape, a larger one looks like a second, black window. It is
 * what makes the window take a pinch there.
 */
private fun Modifier.backing(screen: PicoScreen?): Modifier =
    if (screen == null) background(Color.Black)
    else
        drawBehind {
            val picture =
                if (screen.panel != null) {
                    PictureArea.besidePanel(
                        size.width, size.height, screen.aspect, PANEL_SPACE.toPx(), TOGETHER.toPx())
                } else {
                    PictureArea.whole(size.width, size.height, screen.aspect)
                }
            val inset = BACKING_INSET.toPx()
            drawRect(
                Color.Black,
                Offset(picture.left + inset, picture.top + inset),
                Size(picture.width - 2 * inset, picture.height - 2 * inset),
            )
        }

/**
 * Reports pinches on the picture to the screen's owner, as fractions of the picture.
 *
 * PICO OS turns "look at a spot and pinch" (or a controller ray and its trigger) into an
 * ordinary pointer on the window, so this is plain pointer handling. Events are read on the
 * way down to the children, because the panel's view sits on top of this area.
 */
private fun Modifier.picturePointer(screen: PicoScreen?): Modifier {
    if (screen == null) return this
    return pointerInput(screen, screen.generation) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val panelOpen = screen.panel != null
            val width = size.width.toFloat()
            val height = size.height.toFloat()
            val picture =
                if (panelOpen) {
                    PictureArea.besidePanel(
                        width, height, screen.aspect, PANEL_SPACE.toPx(), TOGETHER.toPx())
                } else {
                    PictureArea.whole(width, height, screen.aspect)
                }
            fun fractionX(x: Float) = ((x - picture.left) / picture.width).coerceIn(0f, 1f)
            fun fractionY(y: Float) = ((y - picture.top) / picture.height).coerceIn(0f, 1f)

            val start = down.position
            if (!picture.contains(start.x, start.y)) return@awaitEachGesture
            if (panelOpen) {
                // While there is a choice to make, the eyes are for the panel alone: a glance
                // that misses it must not click on something in the picture. A pinch well
                // inside the picture means the viewer wants to go back to it.
                if (start.x < picture.left + picture.width - PANEL_MARGIN.toPx()) screen.closePanel()
                return@awaitEachGesture
            }
            var last = start
            if (screen.barMode == PicoScreen.BAR_HOLD) {
                val slop = HOLD_SLOP.toPx()
                val began = System.currentTimeMillis()
                fun note(what: String) =
                    Log.i(
                        PicoStereo.TAG,
                        "pinch $what after ${System.currentTimeMillis() - began} ms, " +
                            "${((last - start).getDistance() / density).toInt()} of ${HOLD_SLOP.value.toInt()} dp",
                    )
                var pressed = true
                var lost = false
                val decided =
                    withTimeoutOrNull(HOLD_STILL_MS) {
                        while (pressed && !lost && (last - start).getDistance() < slop) {
                            val change =
                                awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                lost = true
                            } else {
                                last = change.position
                                pressed = change.pressed
                            }
                        }
                        true
                    }
                if (lost) return@awaitEachGesture
                if (decided == null) {
                    note("held: the bar")
                    screen.showBar()
                    return@awaitEachGesture
                }
                note(if (pressed) "moves" else "let go: a tap")
                if (!pressed) {
                    screen.barShown = false
                    val x = fractionX(start.x)
                    val y = fractionY(start.y)
                    screen.dispatchTouch(MotionEvent.ACTION_DOWN, x, y)
                    Handler(Looper.getMainLooper())
                        .postDelayed({ screen.dispatchTouch(MotionEvent.ACTION_UP, x, y) }, PRESS_MS)
                    return@awaitEachGesture
                }
            }
            // A pinch that goes to the PC also says the viewer is done with the bar.
            if (screen.barMode == PicoScreen.BAR_HANDLE || screen.barMode == PicoScreen.BAR_HOLD) {
                screen.barShown = false
            }
            screen.dispatchTouch(MotionEvent.ACTION_DOWN, fractionX(start.x), fractionY(start.y))
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null) {
                    screen.dispatchTouch(MotionEvent.ACTION_CANCEL, fractionX(last.x), fractionY(last.y))
                    break
                }
                last = change.position
                if (!change.pressed) {
                    screen.dispatchTouch(MotionEvent.ACTION_UP, fractionX(last.x), fractionY(last.y))
                    break
                }
                screen.dispatchTouch(MotionEvent.ACTION_MOVE, fractionX(last.x), fractionY(last.y))
            }
        }
    }
}

/**
 * Everything one picture owns: the texture the app draws into, the panel that shows it, and the
 * converter when flat frames are to become pairs. Built once per [PicoScreen.generation].
 */
private class ScreenPipeline(private val context: Context, private val screen: PicoScreen) {
    private val config = screen.config
    val entity = Entity()
    private val transform = TransformComponent()
    private val material =
        VideoMaterial(
            BlendingMode.OPAQUE,
            VideoDimensionMode.MONO,
            MaterialCullingMode.BACK,
            Color4.BLACK,
        )
    private var texture: SurfaceRenderTexture? = null
    private var panelSurface: Surface? = null
    private var converter: PicoConverter? = null
    private var widthMeters = 1.0f
    private var shiftMeters = 0.0f
    private var planeZ = 0.0f
    private var started = false

    init {
        val aspect = screen.aspect
        entity.components[TransformComponent::class.java] = transform
        entity.components[VideoComponent::class.java] =
            VideoComponent(MeshResource.createPlane(1.0f, 1.0f / aspect, 0.0f), material)
    }

    /** Makes the texture and hands the app its surface. */
    fun start() {
        if (started) return
        started = true
        var input: Surface? = null
        if (config.convert2d) {
            // The converter writes both eyes side by side, so its texture is twice as wide.
            val out = createTexture(config.frameWidth * 2, config.frameHeight)
            if (out != null) {
                val candidate = PicoConverter(context)
                candidate.depth = screen.depthStep.toFloat()
                try {
                    input =
                        candidate.start(
                            out,
                            config.frameWidth,
                            config.frameHeight,
                            config.glProducer,
                            config.frameRate,
                        )
                    candidate.onStall = { PicoStereo.runOnMain(::converterStalled) }
                    converter = candidate
                    screen.converting = true
                    screen.showMessage(context.getString(R.string.picostereo_converting))
                } catch (e: ConverterUnavailable) {
                    Log.w(PicoStereo.TAG, "2D-to-3D conversion unavailable: ${e.message}", e.cause)
                    screen.showMessage(context.getString(R.string.picostereo_converter_unavailable))
                    // Or a window opened anew would try once more, whatever was picked since.
                    screen.converterGone()
                    screen.converterFailed(e.message ?: "unavailable")
                    releaseTexture(immediately = true)
                }
            }
        }
        if (input == null) {
            screen.converting = false
            input = createTexture(config.frameWidth, config.frameHeight)
        }
        applyMode()
        if (input == null) {
            screen.showStatus(context.getString(R.string.picostereo_no_texture))
            return
        }
        Log.i(PicoStereo.TAG, "surface ready: ${config.frameWidth}x${config.frameHeight}" +
            " converting=${screen.converting}")
        screen.deliverSurface(input, config.frameWidth, config.frameHeight)
    }

    private fun createTexture(width: Int, height: Int): Surface? {
        val created = SurfaceRenderTexture(width, height, 3)
        created.toGlobal()
        material.bindSurfaceRenderTexture(created)
        texture = created
        val surface = if (created.valid) created.acquireSurface() else null
        panelSurface = surface
        if (surface == null) Log.w(PicoStereo.TAG, "no surface from a ${width}x$height texture")
        return surface
    }

    private fun converterStalled() {
        if (!started || converter == null) return
        screen.showMessage(context.getString(R.string.picostereo_converter_stalled))
        if (screen.converterFailed("stalled")) {
            screen.reconfigure(config.withConvert2d(false))
        }
    }

    fun applyMode() {
        runCatching { material.setDimensionMode(dimensionMode(screen)) }
            .onFailure { Log.w(PicoStereo.TAG, "setDimensionMode", it) }
    }

    fun applyDepth() {
        converter?.depth = screen.depthStep.toFloat()
    }

    /** How wide the picture is, and how far its middle is to the right of the window's. */
    fun place(width: Float, shift: Float) {
        widthMeters = width
        shiftMeters = shift
        applyTransform()
    }

    /**
     * Puts the panel just in front of the window's own surface. A SpatialView places its content
     * in the middle of the window's depth, which would float the panel well in front of it.
     */
    fun placeOnWindowSurface() {
        planeZ = 0.0f
        applyTransform()
        val global = entity.convertPositionTo(Vector3.ZERO, null)
        // An inline panel must coincide with the page. The normal foreground offset makes
        // an off-centre picture appear larger and shifts it away from its original edges.
        planeZ = -global.z + if (screen.keepsWindowShape) FRONT_OFFSET_METERS else 0.001f
        applyTransform()
    }

    private fun applyTransform() {
        transform.setPosition(Vector3(shiftMeters, 0f, planeZ))
        transform.setScaleVector(Vector3(widthMeters, widthMeters, 1.0f))
    }

    /** Takes the surface back from the app and lets everything go. */
    fun stop() {
        if (!started) return
        started = false
        screen.surfaceLost()
        screen.converting = false
        val stopping = converter
        converter = null
        runCatching { stopping?.stop() }
        runCatching { entity.destroy() }
        releaseTexture(immediately = false)
    }

    private fun releaseTexture(immediately: Boolean) {
        val surface = panelSurface
        val old = texture
        panelSurface = null
        texture = null
        val release = {
            runCatching { surface?.release() }
            runCatching { old?.close() }
            Unit
        }
        if (immediately) release() else Handler(Looper.getMainLooper()).postDelayed(release, RELEASE_DELAY_MS)
    }
}

/** Brings the window to the size asked for, and takes note when the viewer pulls at it. */
@Composable
private fun KeepSize(screen: PicoScreen, width: Float, height: Float) {
    val context = LocalContext.current
    val density = LocalDensity.current
    // The window has the picture's own shape: what is left over would show as a dark edge behind it.
    val aspect = screen.aspect
    LaunchedEffect(screen, screen.wantedWidth, aspect) {
        if (!screen.keepsWindowShape) return@LaunchedEffect
        val shaped = kotlin.math.abs(height - width / aspect) < 8f
        if (shaped && kotlin.math.abs(screen.windowWidth.value - screen.wantedWidth) < 8f) return@LaunchedEffect
        val w = with(density) { screen.wantedWidth.dp.roundToPx() }
        val done = SpatialContainerUtils.resizeCurrentWindowContainer(context, w, (w / aspect).toInt())
        Log.i(PicoStereo.TAG, "window to ${screen.wantedWidth}dp: $done")
    }
    LaunchedEffect(screen, width) {
        if (!screen.keepsWindowShape) return@LaunchedEffect
        // Longer than the system takes to carry out a size asked for above.
        delay(1_500)
        screen.resizedByHand(width)
    }
}

private tailrec fun Context.window(): Window? =
    when (this) {
        is Activity -> window
        is ContextWrapper -> baseContext.window()
        else -> null
    }

@Composable
private fun StereoPanel(screen: PicoScreen, modifier: Modifier = Modifier) {
    val window = LocalContext.current.window()
    val context = LocalContext.current.applicationContext
    val converter = LocalPhysicalLengthConverter.current
    LaunchedEffect(window, screen.hdr) {
        window?.colorMode =
            if (screen.hdr) ActivityInfo.COLOR_MODE_HDR else ActivityInfo.COLOR_MODE_DEFAULT
    }
    BoxWithConstraints(modifier = modifier) {
        val windowWidth = maxWidth
        val windowHeight = maxHeight
        SideEffect {
            screen.windowWidth = windowWidth
            screen.windowHeight = windowHeight
        }
        KeepSize(screen, windowWidth.value, maxHeight.value)
        val areaWidth = converter.dpToLength(maxWidth, LengthUnit.Meters)
        val areaHeight = converter.dpToLength(maxHeight, LengthUnit.Meters)
        // The picture makes room for the panel, so that the two never lie over each other.
        val aside by animateFloatAsState(if (screen.panel != null) 1f else 0f, tween(MOVE_MS))
        val whole = PictureArea.whole(areaWidth, areaHeight, screen.aspect)
        val moved =
            PictureArea.besidePanel(
                areaWidth,
                areaHeight,
                screen.aspect,
                converter.dpToLength(PANEL_SPACE, LengthUnit.Meters),
                converter.dpToLength(TOGETHER, LengthUnit.Meters),
            )
        SideEffect { screen.pictureMeters = whole.width * ScreenSize.SYSTEM_SCALE }
        val pictureWidth = whole.width + (moved.width - whole.width) * aside
        val pictureShift =
            (moved.left + moved.width / 2f - areaWidth / 2f) * aside

        val pipeline = remember { ScreenPipeline(context, screen) }
        DisposableEffect(pipeline) {
            pipeline.start()
            onDispose { pipeline.stop() }
        }
        LaunchedEffect(pipeline, screen.layout, screen.stereoEnabled, screen.converting) {
            pipeline.applyMode()
        }
        LaunchedEffect(pipeline, screen.depthStep) { pipeline.applyDepth() }
        LaunchedEffect(pipeline, pictureWidth, pictureShift) { pipeline.place(pictureWidth, pictureShift) }

        SpatialView(
            modifier = Modifier.fillMaxSize(),
            initial = { content, _ ->
                content.addEntity(pipeline.entity)
                pipeline.placeOnWindowSurface()
            },
        )
    }
}
