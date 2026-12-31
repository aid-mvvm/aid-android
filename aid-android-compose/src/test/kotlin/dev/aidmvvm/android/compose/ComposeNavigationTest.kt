// Covers rendering navigation state and system back in Compose.
package dev.aidmvvm.android.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.performClick
import dev.aidmvvm.android.ClientCoreBinding
import dev.aidmvvm.android.ClientCoreModal
import dev.aidmvvm.android.ClientCoreModalPresentation
import dev.aidmvvm.android.ClientCoreNavigationAdapter
import dev.aidmvvm.android.ClientCoreNavigationState
import dev.aidmvvm.android.ClientCoreSnapshot
import dev.aidmvvm.android.ClientCoreStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

enum class ComposeTestRoute {
    Home,
    Detail,
    Settings,
    SheetModal,
    FullScreenModal,
}

enum class ComposeTestTab {
    First,
    Second,
}

data class ComposeTestModal(
    override val stack: List<ComposeTestRoute>,
    override val modalPresentation: ClientCoreModalPresentation,
) : ClientCoreModal<ComposeTestRoute>

data class ComposeTestNavigation(
    override val activeStack: List<ComposeTestRoute>,
    override val modals: List<ComposeTestModal>,
    override val activeTab: ComposeTestTab?,
) : ClientCoreNavigationState<ComposeTestRoute, ComposeTestModal, ComposeTestTab>

data class ComposeTestSnapshot(
    override val state: ComposeTestNavigation,
    override val revision: Int,
    override val closed: Boolean = false,
) : ClientCoreSnapshot<ComposeTestNavigation, Int>

sealed interface ComposeTestEvent {
    data object Back : ComposeTestEvent
    data object DismissModal : ComposeTestEvent
    data class SelectTab(val tab: ComposeTestTab) : ComposeTestEvent
}

class ComposeTestBinding(
    initialStack: List<ComposeTestRoute> = listOf(ComposeTestRoute.Home),
    initialModals: List<ComposeTestModal> = emptyList(),
    initialTab: ComposeTestTab? = ComposeTestTab.First,
) : ClientCoreBinding<
    ComposeTestSnapshot, ComposeTestNavigation, Int, ComposeTestEvent, Unit, Int, Unit, RuntimeException
> {
    private var current: ComposeTestNavigation =
        ComposeTestNavigation(initialStack, initialModals, initialTab)
    private var revision = 0
    private var closed = false
    private val observers = mutableMapOf<Int, (ComposeTestSnapshot) -> Unit>()
    private var nextToken = 0

    override val failureClass = RuntimeException::class

    var backDispatchCount = 0
        private set
    var dismissDispatchCount = 0
        private set
    var selectTabDispatchCount = 0
        private set

    override fun snapshot(): ComposeTestSnapshot = ComposeTestSnapshot(current, revision, closed)

    override fun dispatch(event: ComposeTestEvent): Unit {
        when (event) {
            ComposeTestEvent.Back -> {
                backDispatchCount++
                current = when {
                    current.modals.isNotEmpty() && current.modals.last().stack.size > 1 -> {
                        val modals = current.modals.toMutableList()
                        val top = modals.last()
                        modals[modals.lastIndex] = top.copy(stack = top.stack.dropLast(1))
                        current.copy(modals = modals)
                    }
                    current.modals.isNotEmpty() -> {
                        current.copy(modals = current.modals.dropLast(1))
                    }
                    current.activeStack.size > 1 -> {
                        current.copy(activeStack = current.activeStack.dropLast(1))
                    }
                    else -> current
                }
            }
            ComposeTestEvent.DismissModal -> {
                dismissDispatchCount++
                if (current.modals.isNotEmpty()) {
                    current = current.copy(modals = current.modals.dropLast(1))
                }
            }
            is ComposeTestEvent.SelectTab -> {
                selectTabDispatchCount++
                current = current.copy(activeTab = event.tab)
            }
        }
        revision++
        val snapshot = snapshot()
        observers.values.toList().forEach { it(snapshot) }
    }

    override fun addSnapshotObserver(observer: (ComposeTestSnapshot) -> Unit): Int {
        val token = nextToken++
        observers[token] = observer
        return token
    }

    override fun removeSnapshotObserver(token: Int): Boolean {
        return observers.remove(token) != null
    }

    override fun close(): List<Unit> {
        closed = true
        return emptyList()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ComposeNavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun render(
        binding: ComposeTestBinding,
        tabs: List<ComposeTestTab> = emptyList(),
    ) {
        val store = ClientCoreStore(binding)
        val adapter = ClientCoreNavigationAdapter(
            store = store,
            navigation = { it },
            backEvent = ComposeTestEvent.Back,
            dismissModalEvent = ComposeTestEvent.DismissModal,
            selectTabEvent = { tab -> ComposeTestEvent.SelectTab(tab) },
        )
        composeRule.setContent {
            ClientCoreNavigation(
                store = store,
                adapter = adapter,
                tabs = tabs,
                tabLabel = { it.name },
                destination = { route ->
                    Box {
                        Text(
                            text = route.name,
                            modifier = Modifier.testTag("destination-${route.name}"),
                        )
                    }
                },
            )
        }
    }

    @Test
    fun displaysTopRouteAndReturnsToRootAfterBack() {
        val binding = ComposeTestBinding(
            initialStack = listOf(ComposeTestRoute.Home, ComposeTestRoute.Detail),
        )
        render(binding)

        composeRule.onNodeWithText(ComposeTestRoute.Detail.name).assertIsDisplayed()
        composeRule.onNodeWithTag("destination-${ComposeTestRoute.Detail.name}").assertIsDisplayed()

        binding.dispatch(ComposeTestEvent.Back)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(ComposeTestRoute.Home.name).assertIsDisplayed()
    }

    @Test
    fun displaysSheetModalRoute() {
        val binding = ComposeTestBinding(
            initialStack = listOf(ComposeTestRoute.Home),
            initialModals = listOf(
                ComposeTestModal(
                    stack = listOf(ComposeTestRoute.SheetModal),
                    modalPresentation = ClientCoreModalPresentation.Sheet,
                ),
            ),
        )
        render(binding)

        composeRule.onNodeWithText(ComposeTestRoute.SheetModal.name).assertIsDisplayed()
    }

    @Test
    fun displaysFullScreenModalRoute() {
        val binding = ComposeTestBinding(
            initialStack = listOf(ComposeTestRoute.Home),
            initialModals = listOf(
                ComposeTestModal(
                    stack = listOf(ComposeTestRoute.FullScreenModal),
                    modalPresentation = ClientCoreModalPresentation.FullScreen,
                ),
            ),
        )
        render(binding)

        composeRule.onNodeWithText(ComposeTestRoute.FullScreenModal.name).assertIsDisplayed()
    }

    @Test
    fun selectsActiveTabAndDispatchesSelectTabOnClick() {
        val binding = ComposeTestBinding(initialTab = ComposeTestTab.First)
        render(binding, tabs = listOf(ComposeTestTab.First, ComposeTestTab.Second))

        composeRule.onNodeWithTag("tab-${ComposeTestTab.First}").assertIsSelected()

        composeRule.onNodeWithTag("tab-${ComposeTestTab.Second}").performClick()
        composeRule.waitForIdle()

        assertEquals(1, binding.selectTabDispatchCount)
        composeRule.onNodeWithTag("tab-${ComposeTestTab.Second}").assertIsSelected()
    }

    @Test
    fun systemBackDispatchesBackAndShowsPreviousRoute() {
        val binding = ComposeTestBinding(
            initialStack = listOf(ComposeTestRoute.Home, ComposeTestRoute.Detail),
        )
        render(binding)

        composeRule.activity.onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()

        assertEquals(1, binding.backDispatchCount)
        composeRule.onNodeWithText(ComposeTestRoute.Home.name).assertIsDisplayed()
    }

    @Test
    fun systemBackAtRootDoesNotDispatchBack() {
        val binding = ComposeTestBinding(
            initialStack = listOf(ComposeTestRoute.Home),
        )
        render(binding)

        composeRule.activity.onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()

        assertEquals(0, binding.backDispatchCount)
        composeRule.onNodeWithText(ComposeTestRoute.Home.name).assertIsDisplayed()
    }

    @Test
    fun systemBackWhileModalIsOpenUpdatesRenderedModalState() {
        val binding = ComposeTestBinding(
            initialStack = listOf(ComposeTestRoute.Home),
            initialModals = listOf(
                ComposeTestModal(
                    stack = listOf(ComposeTestRoute.SheetModal),
                    modalPresentation = ClientCoreModalPresentation.Sheet,
                ),
            ),
        )
        render(binding)

        composeRule.onNodeWithText(ComposeTestRoute.SheetModal.name).assertIsDisplayed()

        composeRule.activity.onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()

        assertEquals(1, binding.backDispatchCount)
        composeRule.onNodeWithText(ComposeTestRoute.Home.name).assertIsDisplayed()
    }
}
