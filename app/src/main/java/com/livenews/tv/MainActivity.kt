package com.livenews.tv

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.livenews.tv.ui.AppScreen
import com.livenews.tv.ui.LiveNewsTheme
import com.livenews.tv.ui.Mode
import com.livenews.tv.ui.TvViewModel

class MainActivity : ComponentActivity() {

    private val vm: TvViewModel by viewModels()

    // OK-button tracking in multi-view (tap = full screen / drop tile, hold = pick up tile).
    private var okDownInMulti = false
    private var okLongPressed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            LiveNewsTheme {
                AppScreen(vm)
            }
        }
    }

    /**
     * Remote keys while watching full screen are handled here, before Compose, so they work
     * regardless of what (if anything) has focus. The guide and quick list use normal focus
     * navigation; BACK is handled by the Compose BackHandler.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val state = vm.state.value
        if (state.mode == Mode.MultiView) {
            if (event.keyCode in OK_KEYS) {
                // Tap vs hold: act on release for a tap; the first key-repeat means a long press.
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> when {
                        event.repeatCount == 0 -> { okDownInMulti = true; okLongPressed = false }
                        okDownInMulti && !okLongPressed -> { okLongPressed = true; vm.startMoveTile() }
                    }
                    KeyEvent.ACTION_UP -> {
                        if (okDownInMulti && !okLongPressed) vm.multiOk()
                        okDownInMulti = false
                        okLongPressed = false
                    }
                }
                return true
            }
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> vm.multiArrow(0, -1)
                    KeyEvent.KEYCODE_DPAD_DOWN -> vm.multiArrow(0, +1)
                    KeyEvent.KEYCODE_DPAD_LEFT -> vm.multiArrow(-1, 0)
                    KeyEvent.KEYCODE_DPAD_RIGHT -> vm.multiArrow(+1, 0)
                    else -> return super.dispatchKeyEvent(event)
                }
                return true
            }
        }
        if (state.mode == Mode.Watching && !state.loading && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> vm.step(-1)
                KeyEvent.KEYCODE_DPAD_DOWN -> vm.step(+1)
                KeyEvent.KEYCODE_CHANNEL_UP -> vm.step(+1)
                KeyEvent.KEYCODE_CHANNEL_DOWN -> vm.step(-1)
                KeyEvent.KEYCODE_DPAD_LEFT -> vm.openQuickList()
                KeyEvent.KEYCODE_DPAD_RIGHT -> vm.openMultiPicker()
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_INFO -> vm.showBanner()
                KeyEvent.KEYCODE_GUIDE,
                KeyEvent.KEYCODE_MENU -> vm.openGuide()
                else -> return super.dispatchKeyEvent(event)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        vm.onStart()
    }

    override fun onStop() {
        vm.onStop()
        super.onStop()
    }
}

private val OK_KEYS = setOf(
    KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER,
)
