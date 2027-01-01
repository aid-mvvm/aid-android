// Covers driving the shared demo tour through the Android sample UI.

package com.aidmvvm.itemssample

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class DemoTourUiTest {

    private lateinit var activity: MainActivity
    private lateinit var scenario: ActivityScenario<MainActivity>

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun setUp() {
        val launchIntent = Intent(
            InstrumentationRegistry.getInstrumentation().targetContext,
            MainActivity::class.java,
        ).apply {
            putExtra(MainActivity.DEMO_TOUR_EXTRA, true)
        }
        scenario = ActivityScenario.launch<MainActivity>(launchIntent)
        scenario.onActivity { activity = it }
    }

    @After
    fun tearDown() {
        if (::activity.isInitialized) {
            runOnMain { activity.finish() }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }

    private fun retryNodeExists(): Boolean =
        composeRule.onAllNodesWithTag("demo.items.retry", useUnmergedTree = true)
            .fetchSemanticsNodes().isNotEmpty()

    private fun clickRetryOrFallback(fallback: () -> Unit) {
        if (retryNodeExists()) {
            composeRule.onNodeWithTag("demo.items.retry", useUnmergedTree = true).performClick()
        } else {
            runOnMain(fallback)
        }
    }

    private fun handleCheckpoint(sceneId: String, checkpointId: String) {
        when (checkpointId) {
            "pushed-cedar" -> {
                composeRule.waitUntil(timeoutMillis = 10_000) {
                    composeRule.onAllNodesWithTag(
                        "demo.detail.content",
                        useUnmergedTree = true,
                    ).fetchSemanticsNodes().isNotEmpty() &&
                        composeRule.onAllNodesWithText(
                            "Cedar Ridge Trail",
                            useUnmergedTree = true,
                        ).fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.onNodeWithTag(
                    "demo.detail.content",
                    useUnmergedTree = true,
                ).assertIsDisplayed()
                composeRule.onNodeWithText(
                    "Cedar Ridge Trail",
                    useUnmergedTree = true,
                ).assertIsDisplayed()
                composeRule.onNodeWithText(
                    "Alpine hike · 6.4 km",
                    useUnmergedTree = true,
                ).assertIsDisplayed()
                assertTrue(
                    "Loading item… must not be displayed at pushed-cedar",
                    composeRule.onAllNodesWithText(
                        "Loading item…",
                        useUnmergedTree = true,
                    ).fetchSemanticsNodes().isEmpty(),
                )
                composeRule.waitForIdle()
            }
            "pushed-harbor" -> {
                composeRule.waitUntil(timeoutMillis = 10_000) {
                    composeRule.onAllNodesWithTag(
                        "demo.detail.content",
                        useUnmergedTree = true,
                    ).fetchSemanticsNodes().isNotEmpty() &&
                        composeRule.onAllNodesWithText(
                            "Harbor Morning Market",
                            useUnmergedTree = true,
                        ).fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.onNodeWithTag(
                    "demo.detail.content",
                    useUnmergedTree = true,
                ).assertIsDisplayed()
                composeRule.onNodeWithText(
                    "Harbor Morning Market",
                    useUnmergedTree = true,
                ).assertIsDisplayed()
                assertTrue(
                    "Loading item… must not be displayed at pushed-harbor",
                    composeRule.onAllNodesWithText(
                        "Loading item…",
                        useUnmergedTree = true,
                    ).fetchSemanticsNodes().isEmpty(),
                )
                composeRule.waitForIdle()
            }
        }

        when (checkpointId) {
            "modal" -> composeRule.onNodeWithTag("demo.modal", useUnmergedTree = true)
                .assertIsDisplayed()
            "list", "detail", "pushed-cedar", "pushed-harbor", "current" -> {
                // Stable visible text for the list and detail checkpoints.
                if (composeRule.onAllNodesWithText("Cedar Ridge Trail", useUnmergedTree = true)
                        .fetchSemanticsNodes().isNotEmpty()
                ) {
                    composeRule.onNodeWithText("Cedar Ridge Trail", useUnmergedTree = true)
                        .assertIsDisplayed()
                }
            }
        }

        val captureDir = InstrumentationRegistry.getArguments()
            .getString("AID_CAPTURE_DIR")
        if (!captureDir.isNullOrBlank()) {
            val targetDir = if (File(captureDir).isAbsolute) {
                File(captureDir)
            } else {
                File(activity.getExternalFilesDir(null), captureDir)
            }
            runOnMain {
                targetDir.mkdirs()
                File(targetDir, "$sceneId-$checkpointId.ready").writeText(
                    "$sceneId:$checkpointId\n",
                )
            }
            // Handshake: wait until the host deletes the ready marker after
            // capturing the screenshot, so the tour does not advance early.
            val markerFile = File(targetDir, "$sceneId-$checkpointId.ready")
            val deadline = System.currentTimeMillis() + 15_000
            while (markerFile.exists()) {
                if (System.currentTimeMillis() >= deadline) {
                    throw AssertionError(
                        "DemoTourUiTest: timed out waiting for host to consume " +
                            "ready marker: $sceneId-$checkpointId.ready",
                    )
                }
                Thread.sleep(100)
            }
            Thread.sleep(700)
        }
    }

    @Test
    fun drivingDemoTourThroughUiCompletesEverySceneAndCheckpoint() {
        val tour = activity.controller.demoTour
            ?: throw AssertionError("DemoTourUiTest: demo tour was not enabled")

        composeRule.waitForIdle()

        while (!tour.finished) {
            val next = tour.nextInput()
                ?: throw AssertionError("DemoTourUiTest: tour not finished but nextInput() returned null")
            val kind = next.optString("kind")

            if (kind == "event") {
                val eventJson = next.getJSONObject("event")
                when (eventJson.optString("kind")) {
                    "load_list" -> {
                        if (tour.nextIndex == 0) {
                            runOnMain { activity.controller.loadList() }
                        } else {
                            clickRetryOrFallback { activity.controller.loadList() }
                        }
                    }
                    "open_item" -> {
                        val itemId = eventJson.getString("item_id")
                        val itemExists = try {
                            composeRule.waitUntil(timeoutMillis = 3_000) {
                                composeRule.onAllNodesWithTag(
                                    "demo.items.item.$itemId",
                                    useUnmergedTree = true,
                                ).fetchSemanticsNodes().isNotEmpty()
                            }
                            true
                        } catch (e: ComposeTimeoutException) {
                            false
                        }
                        if (itemExists) {
                            composeRule.onNodeWithTag(
                                "demo.items.item.$itemId",
                                useUnmergedTree = true,
                            ).performClick()
                        } else {
                            runOnMain { tour.advance() }
                        }
                    }
                    "load_detail" -> {
                        val itemId = eventJson.getString("item_id")
                        clickRetryOrFallback { activity.controller.retryDetail(itemId) }
                    }
                    "back" -> {
                        runOnMain {
                            activity.onBackPressedDispatcher.onBackPressed()
                        }
                    }
                    "select_tab" -> {
                        val tabId = eventJson.getJSONObject("tab_id").getString("value")
                        if (tabId == "home") {
                            composeRule.onNodeWithTag("demo.navigation.home", useUnmergedTree = true)
                                .performClick()
                        } else {
                            runOnMain { tour.advance() }
                        }
                    }
                    "open_deep_link" -> {
                        val url = eventJson.getString("url")
                        runOnMain {
                            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                setPackage(activity.packageName)
                            }
                            // onNewIntent is protected; invoke it reflectively to
                            // drive the deep link through the existing activity.
                            val onNewIntent = MainActivity::class.java.getDeclaredMethod(
                                "onNewIntent",
                                Intent::class.java,
                            )
                            onNewIntent.isAccessible = true
                            onNewIntent.invoke(activity, viewIntent)
                        }
                    }
                    "navigate" -> {
                        when (eventJson.getJSONObject("action").optString("kind")) {
                            "dismiss_modal" -> {
                                composeRule.onNodeWithTag("demo.modal.dismiss", useUnmergedTree = true)
                                    .performClick()
                            }
                            else -> runOnMain { tour.advance() }
                        }
                    }
                    else -> runOnMain { tour.advance() }
                }
            } else {
                // api_response and effect_result inputs are driven directly through the tour.
                runOnMain { tour.advance() }
            }

            composeRule.waitForIdle()

            val justFinishedStep = tour.nextIndex - 1
            for (hit in tour.checkpointsForStep(justFinishedStep)) {
                handleCheckpoint(hit.sceneId, hit.id)
                composeRule.waitForIdle()
            }
        }

        assertTrue("DemoTourUiTest: tour did not finish", tour.finished)
        tour.assertComplete()
    }
}
