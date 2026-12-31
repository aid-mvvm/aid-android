// Covers navigation state rendering and back events for ClientCoreNavigationAdapter.
package dev.aidmvvm.android

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

enum class TestRoute {
    Root,
    Detail,
    Settings,
    Profile,
}

enum class TestTab {
    Home,
    Profile,
}

data class TestModal(
    override val stack: List<TestRoute>,
    override val modalPresentation: ClientCoreModalPresentation,
) : ClientCoreModal<TestRoute>

data class TestNavigationState(
    override val activeStack: List<TestRoute>,
    override val modals: List<TestModal> = emptyList(),
    override val activeTab: TestTab? = null,
) : ClientCoreNavigationState<TestRoute, TestModal, TestTab>

sealed interface NavigationFakeEvent {
    data object Back : NavigationFakeEvent
    data object DismissModal : NavigationFakeEvent
    data class SelectTab(val tab: TestTab) : NavigationFakeEvent
}

class NavigationFakeBinding(
    initialState: TestNavigationState,
) : ClientCoreBinding<
    ClientCoreSnapshotData<TestNavigationState, Int>,
    TestNavigationState,
    Int,
    NavigationFakeEvent,
    Unit,
    Int,
    Unit,
    RuntimeException,
> {
    override val failureClass: KClass<RuntimeException> = RuntimeException::class

    private var currentState: TestNavigationState = initialState
    private var currentRevision: Int = 0
    private var observers: MutableMap<Int, (ClientCoreSnapshotData<TestNavigationState, Int>) -> Unit> = mutableMapOf()
    private var nextToken: Int = 1

    var backCount: Int = 0
        private set
    var dismissModalCount: Int = 0
        private set
    var selectTabCount: Int = 0
        private set

    override fun snapshot(): ClientCoreSnapshotData<TestNavigationState, Int> {
        return ClientCoreSnapshotData(currentRevision, currentState, closed = false)
    }

    override fun dispatch(event: NavigationFakeEvent): Unit {
        when (event) {
            NavigationFakeEvent.Back -> {
                backCount++
                currentState = applyBack(currentState)
            }
            NavigationFakeEvent.DismissModal -> {
                dismissModalCount++
                if (currentState.modals.isNotEmpty()) {
                    currentState = currentState.copy(modals = currentState.modals.dropLast(1))
                }
            }
            is NavigationFakeEvent.SelectTab -> {
                selectTabCount++
                currentState = currentState.copy(activeTab = event.tab)
            }
        }
        currentRevision++
        val snapshot = snapshot()
        observers.values.forEach { it(snapshot) }
    }

    override fun addSnapshotObserver(
        onSnapshot: (ClientCoreSnapshotData<TestNavigationState, Int>) -> Unit,
    ): Int {
        val token = nextToken++
        observers[token] = onSnapshot
        return token
    }

    override fun removeSnapshotObserver(token: Int): Boolean {
        return observers.remove(token) != null
    }

    override fun close(): List<Unit> = emptyList()

    private fun applyBack(state: TestNavigationState): TestNavigationState {
        val topModal = state.modals.lastOrNull()
        if (topModal != null && topModal.stack.size > 1) {
            val updatedModal = topModal.copy(stack = topModal.stack.dropLast(1))
            return state.copy(modals = state.modals.dropLast(1) + updatedModal)
        }
        if (state.modals.isNotEmpty()) {
            return state.copy(modals = state.modals.dropLast(1))
        }
        if (state.activeStack.size > 1) {
            return state.copy(activeStack = state.activeStack.dropLast(1))
        }
        return state
    }
}

class NavigationAdapterTest {

    private fun createAdapter(
        initialState: TestNavigationState,
        selectTabEvent: ((TestTab) -> NavigationFakeEvent)? = { NavigationFakeEvent.SelectTab(it) },
    ): Pair<NavigationFakeBinding, ClientCoreNavigationAdapter<
        ClientCoreSnapshotData<TestNavigationState, Int>,
        TestNavigationState,
        Int,
        NavigationFakeEvent,
        Unit,
        Int,
        Unit,
        RuntimeException,
        TestRoute,
        TestModal,
        TestTab,
        TestNavigationState,
    >> {
        val binding: NavigationFakeBinding = NavigationFakeBinding(initialState)
        val store: ClientCoreStore<
            ClientCoreSnapshotData<TestNavigationState, Int>,
            TestNavigationState,
            Int,
            NavigationFakeEvent,
            Unit,
            Int,
            Unit,
            RuntimeException,
        > = ClientCoreStore(binding)
        val adapter: ClientCoreNavigationAdapter<
            ClientCoreSnapshotData<TestNavigationState, Int>,
            TestNavigationState,
            Int,
            NavigationFakeEvent,
            Unit,
            Int,
            Unit,
            RuntimeException,
            TestRoute,
            TestModal,
            TestTab,
            TestNavigationState,
        > = ClientCoreNavigationAdapter<
            ClientCoreSnapshotData<TestNavigationState, Int>,
            TestNavigationState,
            Int,
            NavigationFakeEvent,
            Unit,
            Int,
            Unit,
            RuntimeException,
            TestRoute,
            TestModal,
            TestTab,
            TestNavigationState,
        >(
            store = store,
            navigation = { state: TestNavigationState -> state },
            backEvent = NavigationFakeEvent.Back,
            dismissModalEvent = NavigationFakeEvent.DismissModal,
            selectTabEvent = selectTabEvent,
        )
        return binding to adapter
    }

    @Test
    fun `path excludes the root route`() {
        val (_, adapter) = createAdapter(
            TestNavigationState(activeStack = listOf(TestRoute.Root, TestRoute.Detail, TestRoute.Settings)),
        )
        assertEquals(TestRoute.Root, adapter.rootRoute)
        assertEquals(listOf(TestRoute.Detail, TestRoute.Settings), adapter.path)
    }

    @Test
    fun `shorter prefix paths count as pops`() {
        assertEquals(1, NavigationStackDiff.popCount(listOf(TestRoute.Detail, TestRoute.Settings), listOf(TestRoute.Detail)))
        assertEquals(2, NavigationStackDiff.popCount(listOf(TestRoute.Detail, TestRoute.Settings), emptyList()))
    }

    @Test
    fun `unchanged longer and non-prefix paths do not count as pops`() {
        assertNull(NavigationStackDiff.popCount(listOf(TestRoute.Detail), listOf(TestRoute.Detail)))
        assertNull(NavigationStackDiff.popCount(listOf(TestRoute.Detail), listOf(TestRoute.Detail, TestRoute.Settings)))
        assertNull(NavigationStackDiff.popCount(listOf(TestRoute.Detail, TestRoute.Settings), listOf(TestRoute.Profile)))
    }

    @Test
    fun `system back on a pushed stack dispatches one back event and updates stack`() {
        val (binding, adapter) = createAdapter(
            TestNavigationState(activeStack = listOf(TestRoute.Root, TestRoute.Detail)),
        )
        assertTrue(adapter.canGoBack)
        assertTrue(adapter.onSystemBack())
        assertEquals(1, binding.backCount)
        assertEquals(listOf(TestRoute.Root), adapter.navigationState.activeStack)
        assertFalse(adapter.canGoBack)
    }

    @Test
    fun `system back at the root with no modal dispatches nothing and returns false`() {
        val (binding, adapter) = createAdapter(
            TestNavigationState(activeStack = listOf(TestRoute.Root)),
        )
        assertFalse(adapter.canGoBack)
        assertFalse(adapter.onSystemBack())
        assertEquals(0, binding.backCount)
    }

    @Test
    fun `system back with a modal deeper than its root pops inside the modal`() {
        val (binding, adapter) = createAdapter(
            TestNavigationState(
                activeStack = listOf(TestRoute.Root),
                modals = listOf(
                    TestModal(
                        stack = listOf(TestRoute.Root, TestRoute.Detail),
                        modalPresentation = ClientCoreModalPresentation.Sheet,
                    ),
                ),
            ),
        )
        assertTrue(adapter.onSystemBack())
        assertEquals(1, binding.backCount)
        assertEquals(1, adapter.modals.size)
        assertEquals(listOf(TestRoute.Root), adapter.modals.single().stack)
    }

    @Test
    fun `system back at a modal root dismisses that modal`() {
        val (binding, adapter) = createAdapter(
            TestNavigationState(
                activeStack = listOf(TestRoute.Root),
                modals = listOf(
                    TestModal(
                        stack = listOf(TestRoute.Root),
                        modalPresentation = ClientCoreModalPresentation.FullScreen,
                    ),
                ),
            ),
        )
        assertTrue(adapter.onSystemBack())
        assertEquals(1, binding.backCount)
        assertTrue(adapter.modals.isEmpty())
    }

    @Test
    fun `gesture or path pop across multiple routes dispatches one back event per route`() {
        val (binding, adapter) = createAdapter(
            TestNavigationState(
                activeStack = listOf(TestRoute.Root, TestRoute.Detail, TestRoute.Settings, TestRoute.Profile),
            ),
        )
        assertEquals(2, adapter.applyPathChange(listOf(TestRoute.Detail)))
        assertEquals(2, binding.backCount)
        assertEquals(listOf(TestRoute.Root, TestRoute.Detail), adapter.navigationState.activeStack)
    }

    @Test
    fun `sheet dismissal dispatches dismiss modal and clears the modal`() {
        val (binding, adapter) = createAdapter(
            TestNavigationState(
                activeStack = listOf(TestRoute.Root),
                modals = listOf(
                    TestModal(
                        stack = listOf(TestRoute.Root),
                        modalPresentation = ClientCoreModalPresentation.Sheet,
                    ),
                ),
            ),
        )
        assertTrue(adapter.isModalPresented(0))
        assertEquals(ClientCoreModalPresentation.Sheet, adapter.modalPresentation(0))
        assertTrue(adapter.applyModalPresentationChange(0, isPresented = false))
        assertEquals(1, binding.dismissModalCount)
        assertTrue(adapter.modals.isEmpty())
    }

    @Test
    fun `presenting change with isPresented true does not dismiss`() {
        val (binding, adapter) = createAdapter(
            TestNavigationState(
                activeStack = listOf(TestRoute.Root),
                modals = listOf(
                    TestModal(
                        stack = listOf(TestRoute.Root),
                        modalPresentation = ClientCoreModalPresentation.Sheet,
                    ),
                ),
            ),
        )
        assertFalse(adapter.applyModalPresentationChange(0, isPresented = true))
        assertEquals(0, binding.dismissModalCount)
        assertEquals(1, adapter.modals.size)
    }

    @Test
    fun `modal path pop only applies to the top modal`() {
        val (binding, adapter) = createAdapter(
            TestNavigationState(
                activeStack = listOf(TestRoute.Root),
                modals = listOf(
                    TestModal(
                        stack = listOf(TestRoute.Root, TestRoute.Detail),
                        modalPresentation = ClientCoreModalPresentation.Sheet,
                    ),
                    TestModal(
                        stack = listOf(TestRoute.Root, TestRoute.Detail, TestRoute.Settings),
                        modalPresentation = ClientCoreModalPresentation.FullScreen,
                    ),
                ),
            ),
        )
        assertEquals(0, adapter.applyModalPathChange(0, emptyList()))
        assertEquals(0, binding.backCount)
        assertEquals(1, adapter.applyModalPathChange(1, listOf(TestRoute.Detail)))
        assertEquals(1, binding.backCount)
        assertEquals(listOf(TestRoute.Root, TestRoute.Detail), adapter.modals.last().stack)
    }

    @Test
    fun `selecting a different tab dispatches select tab and reports new activeTab`() {
        val (binding, adapter) = createAdapter(
            TestNavigationState(activeStack = listOf(TestRoute.Root), activeTab = TestTab.Home),
        )
        assertTrue(adapter.selectTab(TestTab.Profile))
        assertEquals(1, binding.selectTabCount)
        assertEquals(TestTab.Profile, adapter.activeTab)
    }

    @Test
    fun `selecting the active tab dispatches nothing`() {
        val (binding, adapter) = createAdapter(
            TestNavigationState(activeStack = listOf(TestRoute.Root), activeTab = TestTab.Home),
        )
        assertFalse(adapter.selectTab(TestTab.Home))
        assertEquals(0, binding.selectTabCount)
    }
}
