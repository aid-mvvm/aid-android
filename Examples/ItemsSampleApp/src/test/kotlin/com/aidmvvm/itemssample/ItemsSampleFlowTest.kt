// Covers the items sample main flow, list and detail states, deep links, and screenshots.
package com.aidmvvm.itemssample

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uniffi.sample_client_core.ItemDetailStatus
import uniffi.sample_client_core.ItemsListStatus
import uniffi.sample_client_core.ItemsRoute

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ItemsSampleFlowTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun setContentWithTheme(controller: ItemsSampleController, dark: Boolean) {
        val activity = composeRule.activity
        val configuration = Configuration(activity.resources.configuration).apply {
            uiMode = if (dark) {
                (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    Configuration.UI_MODE_NIGHT_YES
            } else {
                (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    Configuration.UI_MODE_NIGHT_NO
            }
            screenWidthDp = 390
            screenHeightDp = 844
        }
        activity.resources.updateConfiguration(configuration, activity.resources.displayMetrics)
        composeRule.setContent {
            // LocalConfiguration is read by ItemsSampleRoot; updating
            // Resources alone does not reliably recompose under Robolectric,
            // so override it in the composition. The production code still
            // follows the system night mode via LocalConfiguration.
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                ItemsSampleRoot(controller = controller)
            }
        }
        composeRule.waitForIdle()
    }

    private fun captureRootBitmap(): Bitmap {
        // captureToImage() on the Compose root times out under Robolectric
        // (ComposeTimeoutException) even when the composition is idle.
        // Draw the activity window directly instead; this renders the
        // same composition, including the LocalConfiguration override
        // applied in setContentWithTheme.
        composeRule.waitForIdle()
        val decorView = composeRule.activity.window.decorView
        composeRule.waitForIdle()
        val width = decorView.width.takeIf { it > 0 }
            ?: composeRule.activity.resources.displayMetrics.widthPixels
        val height = decorView.height.takeIf { it > 0 }
            ?: composeRule.activity.resources.displayMetrics.heightPixels
        assertTrue("Captured screenshot dimensions must not be empty", width > 0 && height > 0)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        decorView.draw(canvas)
        assertTrue("Captured screenshot bitmap must not be empty", bitmap.width > 0 && bitmap.height > 0)
        return bitmap
    }

    private fun writePng(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { output ->
            assertTrue(
                "Failed to write PNG screenshot to ${file.path}",
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output),
            )
        }
        assertTrue("Screenshot file must exist: ${file.path}", file.exists())
        assertTrue("Screenshot file must be non-empty: ${file.path}", file.length() > 0L)
    }

    @Test
    fun mainListDetailAndBackFlowShowsListDetailAndListAgain() {
        val pendingController = ItemsSampleController(mode = SampleTransportMode.Success)
        pendingController.loadList(executeEffects = false)
        assertTrue(
            "Expected list state to be loading, got ${pendingController.store.state.value.list}",
            pendingController.store.state.value.list is ItemsListStatus.Loading,
        )

        val controller = ItemsSampleController(mode = SampleTransportMode.Success)
        controller.loadList()
        val loadedList = controller.store.state.value.list
        assertTrue(
            "Expected list state to be loaded, got $loadedList",
            loadedList is ItemsListStatus.Loaded,
        )
        loadedList as ItemsListStatus.Loaded
        assertEquals(3, loadedList.items.size)
        assertEquals(listOf("item-1", "item-2", "item-3"), loadedList.items.map { it.id })

        assertEquals(ItemsRoute.List, controller.adapter.rootRoute)
        assertTrue("Expected navigation path to be empty", controller.adapter.path.isEmpty())

        setContentWithTheme(controller, dark = false)
        composeRule.onNodeWithText("Sample Item 1").assertIsDisplayed()

        controller.openItem("item-1")
        assertEquals(ItemsRoute.Detail("item-1"), controller.adapter.navigationState.activeStack.lastOrNull())
        assertEquals(listOf(ItemsRoute.Detail("item-1")), controller.adapter.navigationState.activeStack)
        assertTrue("Expected detail to be the root of its tab", controller.adapter.path.isEmpty())
        val loadedDetail = controller.store.state.value.detail
        assertTrue(
            "Expected detail state to be loaded, got $loadedDetail",
            loadedDetail is ItemDetailStatus.Loaded,
        )
        loadedDetail as ItemDetailStatus.Loaded
        assertEquals("item-1", loadedDetail.item.id)

        composeRule.waitForIdle()
        composeRule.onNodeWithText(loadedDetail.item.body).performScrollTo().assertIsDisplayed()

        controller.goBack()
        composeRule.waitForIdle()
        assertTrue("Expected navigation path to be empty after back", controller.adapter.path.isEmpty())
        assertEquals(ItemsRoute.List, controller.adapter.navigationState.activeStack.lastOrNull())
        composeRule.onNodeWithText("Sample Item 1").assertIsDisplayed()
    }

    @Test
    fun emptyListStateShowsNoItems() {
        val controller = ItemsSampleController(mode = SampleTransportMode.Empty)
        controller.loadList()
        assertTrue(
            "Expected list state to be empty, got ${controller.store.state.value.list}",
            controller.store.state.value.list is ItemsListStatus.Empty,
        )

        setContentWithTheme(controller, dark = false)
        composeRule.onNodeWithText("No items").assertIsDisplayed()
    }

    @Test
    fun listAndDetailErrorStatesShowErrorMessages() {
        val controller = ItemsSampleController(mode = SampleTransportMode.Error)
        controller.loadList()
        val listError = controller.store.state.value.list
        assertTrue(
            "Expected list state to be error, got $listError",
            listError is ItemsListStatus.Error,
        )
        assertFalse("List error message must not be empty", (listError as ItemsListStatus.Error).message.isEmpty())

        setContentWithTheme(controller, dark = false)
        composeRule.onNodeWithText("Unable to load items").assertIsDisplayed()

        controller.openItem("item-1")
        val detailError = controller.store.state.value.detail
        assertTrue(
            "Expected detail state to be error, got $detailError",
            detailError is ItemDetailStatus.Error,
        )
        detailError as ItemDetailStatus.Error
        assertEquals("item-1", detailError.itemId)
        assertFalse("Detail error message must not be empty", detailError.message.isEmpty())

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unable to load item").assertIsDisplayed()
    }

    @Test
    fun deepLinkOpensDetailAndBackClearsPath() {
        val controller = ItemsSampleController(mode = SampleTransportMode.Success)
        controller.openDeepLink("aid://items/detail?id=item-2")
        assertEquals(ItemsRoute.Detail("item-2"), controller.adapter.navigationState.activeStack.lastOrNull())
        assertEquals(listOf(ItemsRoute.Detail("item-2")), controller.adapter.navigationState.activeStack)
        assertTrue("Expected detail to be the root of its tab", controller.adapter.path.isEmpty())
        val loadedDetail = controller.store.state.value.detail
        assertTrue(
            "Expected detail state to be loaded, got $loadedDetail",
            loadedDetail is ItemDetailStatus.Loaded,
        )
        assertEquals("item-2", (loadedDetail as ItemDetailStatus.Loaded).item.id)

        setContentWithTheme(controller, dark = false)
        composeRule.onNodeWithText(loadedDetail.item.body).performScrollTo().assertIsDisplayed()

        controller.goBack()
        composeRule.waitForIdle()
        assertTrue("Expected navigation path to be empty after back", controller.adapter.path.isEmpty())
        assertEquals(ItemsRoute.List, controller.adapter.navigationState.activeStack.lastOrNull())
        composeRule.onNodeWithText("Sample Item 1").assertIsDisplayed()
    }

    @Test
    fun deepLinkIntentLaunchesMainActivity() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("aid://items/detail?id=item-2")).apply {
            setPackage(context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            assertNotNull(scenario)
            scenario.onActivity { activity ->
                assertNotNull(activity)
            }
        }
    }

    @Test
    fun closeCancelsOutstandingLoadingEffect() {
        val controller = ItemsSampleController(mode = SampleTransportMode.Success)
        controller.loadList(executeEffects = false)
        val cancelled = controller.close()
        assertFalse("Expected close to return cancel effects", cancelled.isEmpty())
        assertTrue("Expected store to be closed", controller.store.isClosed)
    }

    private fun screenshotDirectory(): File? {
        val screenshotDirPath = System.getenv("AID_SCREENSHOT_DIR")
        return if (!screenshotDirPath.isNullOrEmpty()) {
            File(screenshotDirPath).also { it.mkdirs() }
        } else {
            null
        }
    }

    // One capture per test method: createAndroidComposeRule allows
    // setContent only once per rule/test, and each test gets a fresh rule.
    private fun captureScreenshot(fileName: String, dark: Boolean, detailId: String?) {
        val controller = ItemsSampleController(mode = SampleTransportMode.Success)
        controller.loadList()
        if (detailId != null) {
            controller.openItem(detailId)
            val loadedDetail = controller.store.state.value.detail
            assertTrue(
                "Expected detail state to be loaded, got $loadedDetail",
                loadedDetail is ItemDetailStatus.Loaded,
            )
            assertEquals(detailId, (loadedDetail as ItemDetailStatus.Loaded).item.id)
        }
        setContentWithTheme(controller, dark = dark)
        val bitmap = captureRootBitmap()
        val directory = screenshotDirectory() ?: return
        writePng(bitmap, File(directory, fileName))
    }

    @Test
    fun screenshotListLight() {
        captureScreenshot("items-list-light.png", dark = false, detailId = null)
    }

    @Test
    fun screenshotListDark() {
        captureScreenshot("items-list-dark.png", dark = true, detailId = null)
    }

    @Test
    fun screenshotDetailLight() {
        captureScreenshot("items-detail-light.png", dark = false, detailId = "item-2")
    }

    @Test
    fun screenshotDetailDark() {
        captureScreenshot("items-detail-dark.png", dark = true, detailId = "item-2")
    }
}
