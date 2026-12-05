package org.fetchbird.benchmark

import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScrollAndNavigationBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun downloadsScrollAndTabSwipes() {
        benchmarkRule.measureRepeated(
            packageName = StartupBenchmark.TARGET_PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            iterations = 5,
            startupMode = StartupMode.WARM,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                device.wait(Until.hasObject(By.text("Downloads")), 5_000)
            }
        ) {
            val contentArea = device.findObject(By.scrollable(true))
            contentArea?.setGestureMargin(device.displayWidth / 8)
            contentArea?.fling(Direction.DOWN)
            device.waitForIdle()
            contentArea?.fling(Direction.UP)
            device.waitForIdle()

            // Swipe across Queue -> Activity -> Settings -> back to Downloads
            for (tabLabel in listOf("Queue", "Activity", "Settings", "Downloads")) {
                device.findObject(By.text(tabLabel))?.click()
                device.waitForIdle()
            }
        }
    }

    @Test
    fun openAddDownloadAndBrowserSniffer() {
        benchmarkRule.measureRepeated(
            packageName = StartupBenchmark.TARGET_PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            iterations = 4,
            startupMode = StartupMode.WARM,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                device.wait(Until.hasObject(By.desc("Add download")), 5_000)
            }
        ) {
            device.findObject(By.desc("Add download"))?.click()
            device.wait(Until.hasObject(By.text("New download")), 3_000)
            device.pressBack()
            device.waitForIdle()

            device.findObject(By.desc("Web media browser"))?.click()
            device.wait(Until.hasObject(By.text("Web media browser")), 3_000)
            device.pressBack()
            device.waitForIdle()
        }
    }
}
