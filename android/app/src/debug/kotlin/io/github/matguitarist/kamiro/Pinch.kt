package io.github.matguitarist.kamiro

import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent

/**
 * Two fingers for tools/test-android.py, which adb's own "input" doesn't have. It runs in adb's shell, not in the app:
 * CLASSPATH=<the APK> app_process / io.github.matguitarist.kamiro.Pinch x y from to
 * The fingers are on one level line around x, y, and go from one distance to the other.
 */
object Pinch {
    @JvmStatic
    fun main(args: Array<String>) {
        val (x, y, from, to) = args.map { it.toFloat() }
        // Android 14 moved it.
        val home = runCatching { Class.forName("android.hardware.input.InputManagerGlobal") }.getOrElse { Class.forName("android.hardware.input.InputManager") }
        val manager = home.getMethod("getInstance").invoke(null)!!
        val inject = manager.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, apart: Float, fingers: Int = 2) {
            val ids = Array(fingers) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val places = Array(fingers) { at ->
                MotionEvent.PointerCoords().apply { this.x = x + (if (at == 0) -apart else apart) / 2; this.y = y; pressure = 1f; size = 1f }
            }
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, fingers, ids, places, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            inject.invoke(manager, event, 2)
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(MotionEvent.ACTION_DOWN, from, 1)
        send(MotionEvent.ACTION_POINTER_DOWN or second, from)
        for (step in 1..STEPS) {
            send(MotionEvent.ACTION_MOVE, from + (to - from) * step / STEPS)
            Thread.sleep(16)
        }
        send(MotionEvent.ACTION_POINTER_UP or second, to)
        send(MotionEvent.ACTION_UP, to, 1)
    }

    private const val STEPS = 20
}
