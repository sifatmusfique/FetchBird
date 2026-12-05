package org.fetchbird.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generateBaselineProfile() {
        rule.collect(
            packageName = StartupBenchmark.TARGET_PACKAGE,
            includeInStartupProfile = true
        ) {
            pressHome()
            startActivityAndWait()
            device.wait(Until.hasObject(By.text("Downloads")), 5_000)

            for (tab in listOf("Queue", "Activity", "Settings", "Downloads")) {
                device.findObject(By.text(tab))?.click()
                device.waitForIdle()
            }

            device.findObject(By.desc("Add download"))?.click()
            device.waitForIdle()
            device.pressBack()
            device.waitForIdle()

            device.findObject(By.desc("Web media browser"))?.click()
            device.waitForIdle()
            device.pressBack()
            device.waitForIdle()
        }
    }
}
