package com.archieapps.chatapp

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.test.platform.app.InstrumentationRegistry
import com.archieapps.chatapp.app.MainActivity
import com.archieapps.chatapp.ui.photo.PhotoPager
import com.archieapps.chatapp.ui.photo.ViewerPhoto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

class PhotoPagerTest {
    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val photos = List(3) { ViewerPhoto("$it", null, 0.5f, "Ana", mine = false, createdAt = 0) }
    private lateinit var activity: MainActivity
    private var index by mutableIntStateOf(1)
    private var taps = 0

    @Volatile
    private var origin = Offset.Zero

    @Volatile
    private var corner = Offset.Zero

    private val scale: Float get() = (corner.x - origin.x) / PROBE
    private val width: Float get() = activity.window.decorView.width.toFloat()
    private val center: Offset get() = Offset(width / 2, activity.window.decorView.height / 2f)

    @Before
    fun open() {
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity = instrumentation.startActivitySync(intent) as MainActivity
        instrumentation.runOnMainSync {
            activity.setContent {
                PhotoPager(photos, index, onIndex = { index = it }, onTap = { taps++ }) { photo ->
                    Box(
                        Modifier.fillMaxSize().onGloballyPositioned {
                            if (photo.messageId != "$index") return@onGloballyPositioned
                            origin = it.localToWindow(Offset.Zero)
                            corner = it.localToWindow(Offset(PROBE, 0f))
                        },
                    )
                }
            }
        }
        rest()
    }

    @After
    fun close() = instrumentation.runOnMainSync { activity.finish() }

    private fun rest() {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(900)
    }

    private fun touch(steps: Int, fingers: List<(Float) -> Offset>) {
        val start = SystemClock.uptimeMillis()
        val properties = Array(fingers.size) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        fun send(action: Int, progress: Float, count: Int) {
            val coordinates = Array(fingers.size) {
                val at = fingers[it](progress)
                MotionEvent.PointerCoords().apply { x = at.x; y = at.y; pressure = 1f; size = 1f }
            }
            val event = MotionEvent.obtain(
                start, SystemClock.uptimeMillis(), action, count, properties, coordinates, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            instrumentation.sendPointerSync(event)
            event.recycle()
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(MotionEvent.ACTION_DOWN, 0f, 1)
        if (fingers.size > 1) send(MotionEvent.ACTION_POINTER_DOWN or second, 0f, 2)
        for (step in 1..steps) {
            SystemClock.sleep(10)
            send(MotionEvent.ACTION_MOVE, step / steps.toFloat(), fingers.size)
        }
        if (fingers.size > 1) send(MotionEvent.ACTION_POINTER_UP or second, 1f, 2)
        send(MotionEvent.ACTION_UP, 1f, 1)
    }

    private fun pinch(from: Float, to: Float) {
        val middle = center
        fun finger(side: Int) = { progress: Float -> Offset(middle.x, middle.y + side * (from + (to - from) * progress)) }
        touch(30, listOf(finger(-1), finger(1)))
        rest()
    }

    private fun swipe(distance: Float, steps: Int = 10) {
        val middle = center
        touch(steps, listOf({ Offset(middle.x + distance * (it - 0.5f), middle.y) }))
        rest()
    }

    private fun tap(at: Offset) = touch(0, listOf({ at }))

    @Test
    fun pinchingZoomsUpToFiveTimesAndSettles() {
        pinch(from = 100f, to = 300f)
        assertEquals(3f, scale, 0.15f)
        assertEquals(1, index)
        pinch(from = 60f, to = 600f)
        assertEquals(5f, scale, 0.01f)
        pinch(from = 600f, to = 40f)
        assertEquals(1f, scale, 0.01f)
        assertEquals(0f, origin.x, 1f)
        assertEquals(0, taps)
    }

    @Test
    fun doubleTapZoomsWhereTouchedAndBack() {
        val point = Offset(width * 0.7f, center.y)
        tap(point)
        tap(point)
        rest()
        assertEquals(2.5f, scale, 0.02f)
        assertTrue(origin.x < 0)
        val zoomed = origin.x
        swipe(300f)
        assertTrue(origin.x > zoomed)
        assertEquals(1, index)
        tap(point)
        tap(point)
        rest()
        assertEquals(1f, scale, 0.01f)
        assertEquals(0, taps)
    }

    @Test
    fun swipesChangeThePhotoAndStopAtTheEnds() {
        swipe(-width * 0.5f)
        assertEquals(2, index)
        assertEquals(0f, origin.x, 1f)
        swipe(-width * 0.5f)
        assertEquals(2, index)
        assertTrue(abs(origin.x) <= 1f)
        swipe(width * 0.1f, steps = 60)
        assertEquals(2, index)
        swipe(width * 0.5f)
        swipe(width * 0.5f)
        assertEquals(0, index)
        tap(center)
        rest()
        assertEquals(1, taps)
    }

    private companion object {
        const val PROBE = 100f
    }
}
