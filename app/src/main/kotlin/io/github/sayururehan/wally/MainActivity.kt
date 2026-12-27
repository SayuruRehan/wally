package io.github.sayururehan.wally

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sayururehan.wally.data.Theme
import io.github.sayururehan.wally.ui.App
import io.github.sayururehan.wally.ui.LockScreen
import io.github.sayururehan.wally.ui.WallyTheme
import io.github.sayururehan.wally.ui.pageColor

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private lateinit var lock: Lock

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lock = Lock(this)
        enableEdgeToEdge()
        setContent {
            val prefs by vm.prefs.collectAsStateWithLifecycle()
            val locked by vm.locked.collectAsStateWithLifecycle()
            val dark = when (prefs.theme) { Theme.SYSTEM -> isSystemInDarkTheme(); Theme.LIGHT -> false; Theme.DARK -> true }
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
                window.setBackgroundDrawable(ColorDrawable(pageColor(dark).toArgb()))
            }
            LaunchedEffect(prefs.lock) { lock.hideInRecents(prefs.lock) }
            // Nothing of the app is drawn while it is locked. This keeps its place, and a half-typed entry, for afterwards.
            val held = rememberSaveableStateHolder()
            WallyTheme(dark) {
                CompositionLocalProvider(LocalLock provides lock) {
                    if (locked) LockScreen(::unlock) else held.SaveableStateProvider("app") { App(vm) }
                }
            }
        }
    }

    private fun unlock() {
        // Without a screen lock on the phone there is nothing to ask for, and the user must not be shut out of their own data.
        if (!lock.available()) { vm.locked.value = false; vm.setPrefs(vm.prefs.value.copy(lock = false)); return }
        lock.ask("Unlock Wally") { ok -> if (ok) vm.locked.value = false }
    }

    override fun onStart() {
        super.onStart()
        vm.returned()
        if (vm.locked.value) window.decorView.post { unlock() }
    }

    override fun onStop() {
        super.onStop()
        vm.left()
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }
}
