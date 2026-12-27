package io.github.sayururehan.wally

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sayururehan.wally.update.Updater
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Not a normal test: Android stops the app, and this test with it, when the update installs.
 * scripts/emulator-test.sh runs it by itself, then checks which version is installed.
 */
@RunWith(AndroidJUnit4::class)
class SelfUpdateTest {
    @Test fun installsNewerVersionOverItself() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Updater(context).installFile(File(context.cacheDir, "newer.apk"))
        Thread.sleep(60_000)
        throw AssertionError("Still running after a minute. Status: ${Updater.status.value}")
    }
}
