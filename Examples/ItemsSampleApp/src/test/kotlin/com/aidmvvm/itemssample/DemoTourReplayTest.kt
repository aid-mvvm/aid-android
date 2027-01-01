// Covers replaying the shared Android demo tour and detecting missing scenes or mismatched steps.

package com.aidmvvm.itemssample

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.sample_client_core.ItemsListStatus
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoTourReplayTest {

    private fun loadTourJson(): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, ".generated/sample-bindings/assets/demo_tour.json")
            if (candidate.isFile) {
                return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("DemoTourReplayTest: staged demo_tour.json not found from ${System.getProperty("user.dir")}")
    }

    private fun loadTour(): DemoTour = DemoTour(loadTourJson())

    @Test
    fun replayingAndroidDemoTourCompletesEveryApplicableSceneAndCheckpoint() {
        val tour = loadTour()
        val controller = ItemsSampleController(demoTour = tour)
        try {
            // Demo mode does not auto-load: the list is still idle before any step runs.
            assertTrue(controller.store.state.value.list is ItemsListStatus.Idle)
            assertEquals(0, tour.nextIndex)
            assertFalse(tour.finished)

            val completedSteps = mutableSetOf<Int>()
            val observedCheckpoints = mutableSetOf<String>()

            while (!tour.finished) {
                val next = tour.nextInput()
                    ?: throw AssertionError("DemoTourReplayTest: tour not finished but nextInput() returned null")
                val kind = next.optString("kind")
                if (kind == "event") {
                    val eventJson = next.getJSONObject("event")
                    when (eventJson.optString("kind")) {
                        "load_list" -> controller.loadList()
                        "open_item" -> controller.openItem(eventJson.getString("item_id"))
                        "load_detail" -> controller.retryDetail(eventJson.getString("item_id"))
                        "back" -> controller.goBack()
                        "select_tab" -> {
                            val tabId = eventJson.getJSONObject("tab_id").getString("value")
                            if (tabId == "home") {
                                controller.goHome()
                            } else {
                                tour.advance()
                            }
                        }
                        "open_deep_link" -> controller.openDeepLink(eventJson.getString("url"))
                        "navigate" -> {
                            when (eventJson.getJSONObject("action").optString("kind")) {
                                "dismiss_modal" -> controller.dismissModal()
                                else -> tour.advance()
                            }
                        }
                        else -> tour.advance()
                    }
                } else {
                    // api_response and effect_result inputs are driven directly through the tour.
                    tour.advance()
                }

                val justFinishedStep = tour.nextIndex - 1
                completedSteps.add(justFinishedStep)
                for (hit in tour.checkpointsForStep(justFinishedStep)) {
                    observedCheckpoints.add("${hit.sceneId}:${hit.id}")
                }
            }

            // Reaching completion proves the expected cannot_pop_root step did not abort the replay.
            assertTrue(tour.finished)
            tour.assertComplete()

            for (scene in tour.scenes) {
                assertTrue(
                    "Scene ${scene.id} did not complete",
                    scene.endStep - 1 in completedSteps,
                )
                for (checkpoint in scene.checkpoints) {
                    assertTrue(
                        "Checkpoint ${scene.id}:${checkpoint.id} was not observed",
                        "${scene.id}:${checkpoint.id}" in observedCheckpoints,
                    )
                }
            }
        } finally {
            controller.close()
        }
    }

    @Test
    fun missingRequiredAndroidSceneFailsToParse() {
        val root = JSONObject(loadTourJson())
        val scenes = root.getJSONArray("scenes")
        val filtered = org.json.JSONArray()
        for (i in 0 until scenes.length()) {
            val scene = scenes.getJSONObject(i)
            if (scene.optString("id") != "modal") {
                filtered.put(scene)
            }
        }
        root.put("scenes", filtered)

        assertThrows(IllegalArgumentException::class.java) {
            DemoTour(root.toString())
        }
    }

    @Test
    fun mismatchedUiEventFailsTheTour() {
        val tour = loadTour()
        val controller = ItemsSampleController(demoTour = tour)
        try {
            // The first event is load_list, so opening an item must be rejected.
            assertThrows(AssertionError::class.java) {
                controller.openItem("cedar-ridge")
            }
        } finally {
            controller.close()
        }
    }

    @Test
    fun unsupportedSchemaVersionFailsToParse() {
        val root = JSONObject(loadTourJson())
        root.put("schema_version", 2)

        assertThrows(IllegalArgumentException::class.java) {
            DemoTour(root.toString())
        }
    }
}
