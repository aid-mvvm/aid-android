// Covers navigation rendering and back events against the real generated sample client-core bindings.
// Exercises ClientCoreNavigationAdapter through SampleAppBinding and ClientCoreStore.
package dev.aidmvvm.android.sample

import dev.aidmvvm.android.ClientCoreModal
import dev.aidmvvm.android.ClientCoreModalPresentation
import dev.aidmvvm.android.ClientCoreNavigationAdapter
import dev.aidmvvm.android.ClientCoreNavigationState
import dev.aidmvvm.android.ClientCoreSnapshotData
import dev.aidmvvm.android.ClientCoreStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import uniffi.aid_mvvm_core.CancelEffect
import uniffi.aid_mvvm_core.ObserverId
import uniffi.aid_mvvm_router.ModalPresentation
import uniffi.aid_mvvm_router.TabId
import uniffi.sample_client_core.AppDispatchOutcome
import uniffi.sample_client_core.AppModalEntry
import uniffi.sample_client_core.AppNavigationAction
import uniffi.sample_client_core.AppNavigationState
import uniffi.sample_client_core.SampleApp
import uniffi.sample_client_core.SampleConfig
import uniffi.sample_client_core.SampleEvent
import uniffi.sample_client_core.SampleException
import uniffi.sample_client_core.SampleRoute
import uniffi.sample_client_core.SampleState

private class SampleModal(
    private val entry: AppModalEntry,
) : ClientCoreModal<SampleRoute> {
    override val stack: List<SampleRoute> = entry.stack
    override val modalPresentation: ClientCoreModalPresentation =
        when (entry.presentation) {
            ModalPresentation.SHEET -> ClientCoreModalPresentation.Sheet
            ModalPresentation.FULL_SCREEN -> ClientCoreModalPresentation.FullScreen
        }
}

private class SampleNavigation(
    private val state: AppNavigationState,
) : ClientCoreNavigationState<SampleRoute, SampleModal, TabId> {
    override val activeStack: List<SampleRoute> = state.activeStack
    override val modals: List<SampleModal> = state.modals.map(::SampleModal)
    override val activeTab: TabId? = state.activeTab
}

private class SampleNavigationFixture {
    val app: SampleApp = SampleApp(
        SampleConfig(
            apiBaseUrl = "https://example.invalid",
            environment = "test",
            maxItems = 50u,
        ),
    )
    private val binding: SampleAppBinding = SampleAppBinding(app)
    val store: ClientCoreStore<
        ClientCoreSnapshotData<SampleState, UInt>,
        SampleState,
        UInt,
        SampleEvent,
        AppDispatchOutcome,
        ObserverId,
        CancelEffect,
        SampleException,
        > = ClientCoreStore(binding)
    val adapter: ClientCoreNavigationAdapter<
        ClientCoreSnapshotData<SampleState, UInt>,
        SampleState,
        UInt,
        SampleEvent,
        AppDispatchOutcome,
        ObserverId,
        CancelEffect,
        SampleException,
        SampleRoute,
        SampleModal,
        TabId,
        SampleNavigation,
        > =
        ClientCoreNavigationAdapter(
            store = store,
            navigation = { state: SampleState -> SampleNavigation(state.navigation) },
            backEvent = SampleEvent.Navigate(AppNavigationAction.Back),
            dismissModalEvent = SampleEvent.Navigate(AppNavigationAction.DismissModal),
        )

    fun close() {
        try {
            store.close()
        } finally {
            app.close()
        }
    }
}

class SampleNavigationIntegrationTest {

    @Test
    fun `initial navigation renders Home as root and an empty path`() {
        val fixture = SampleNavigationFixture()
        try {
            assertEquals(SampleRoute.Home, fixture.adapter.rootRoute)
            assertEquals(emptyList<SampleRoute>(), fixture.adapter.path)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun `pushing Settings renders Settings on the path`() {
        val fixture = SampleNavigationFixture()
        try {
            fixture.store.dispatch(SampleEvent.Navigate(AppNavigationAction.Push(SampleRoute.Settings)))

            assertEquals(SampleRoute.Home, fixture.adapter.rootRoute)
            assertEquals(listOf(SampleRoute.Settings), fixture.adapter.path)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun `system back after pushing Settings renders Home again`() {
        val fixture = SampleNavigationFixture()
        try {
            fixture.store.dispatch(SampleEvent.Navigate(AppNavigationAction.Push(SampleRoute.Settings)))

            assertTrue(fixture.adapter.onSystemBack())

            assertEquals(SampleRoute.Home, fixture.adapter.rootRoute)
            assertEquals(emptyList<SampleRoute>(), fixture.adapter.path)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun `presenting HelpModal as a sheet renders one modal with Sheet presentation`() {
        val fixture = SampleNavigationFixture()
        try {
            fixture.store.dispatch(
                SampleEvent.Navigate(
                    AppNavigationAction.PresentModal(SampleRoute.HelpModal, ModalPresentation.SHEET),
                ),
            )

            assertEquals(1, fixture.adapter.modals.size)
            assertEquals(SampleRoute.HelpModal, fixture.adapter.modalRoot(0))
            assertEquals(ClientCoreModalPresentation.Sheet, fixture.adapter.modalPresentation(0))
        } finally {
            fixture.close()
        }
    }

    @Test
    fun `system back while a sheet is open dismisses it and renders Home`() {
        val fixture = SampleNavigationFixture()
        try {
            fixture.store.dispatch(
                SampleEvent.Navigate(
                    AppNavigationAction.PresentModal(SampleRoute.HelpModal, ModalPresentation.SHEET),
                ),
            )

            assertTrue(fixture.adapter.onSystemBack())

            assertEquals(emptyList<SampleModal>(), fixture.adapter.modals)
            assertEquals(SampleRoute.Home, fixture.adapter.rootRoute)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun `dismissing a sheet through applyModalPresentationChange clears the modal`() {
        val fixture = SampleNavigationFixture()
        try {
            fixture.store.dispatch(
                SampleEvent.Navigate(
                    AppNavigationAction.PresentModal(SampleRoute.HelpModal, ModalPresentation.SHEET),
                ),
            )

            assertTrue(fixture.adapter.applyModalPresentationChange(0, isPresented = false))

            assertEquals(emptyList<SampleModal>(), fixture.adapter.modals)
            assertEquals(SampleRoute.Home, fixture.adapter.rootRoute)
        } finally {
            fixture.close()
        }
    }
}
