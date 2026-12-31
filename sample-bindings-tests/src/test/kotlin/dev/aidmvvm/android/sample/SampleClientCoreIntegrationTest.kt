package dev.aidmvvm.android.sample

import dev.aidmvvm.android.ClientCoreError
import dev.aidmvvm.android.ClientCoreException
import dev.aidmvvm.android.ClientCoreSnapshotData
import dev.aidmvvm.android.ClientCoreStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import uniffi.aid_mvvm_core.CancelEffect
import uniffi.aid_mvvm_core.CoreException
import uniffi.aid_mvvm_core.ObserverId
import uniffi.sample_client_core.AppDispatchOutcome
import uniffi.sample_client_core.CatalogItem
import uniffi.sample_client_core.CatalogItem as CatalogItemAlias
import uniffi.sample_client_core.ItemSummary
import uniffi.sample_client_core.ItemsApp
import uniffi.sample_client_core.ItemsDispatchOutcome
import uniffi.sample_client_core.ItemsEvent
import uniffi.sample_client_core.ItemsException
import uniffi.sample_client_core.ItemsListStatus
import uniffi.sample_client_core.ItemsState
import uniffi.sample_client_core.SampleApp
import uniffi.sample_client_core.SampleConfig
import uniffi.sample_client_core.SampleEvent
import uniffi.sample_client_core.SampleException
import uniffi.sample_client_core.SampleState

class SampleClientCoreIntegrationTest {

    private fun sampleConfig() = SampleConfig(
        apiBaseUrl = "https://example.invalid",
        environment = "test",
        maxItems = 50u,
    )

    @Test
    fun `SampleApp dispatch updates StateFlow for LoadItems and ItemsLoaded`() {
        val app = SampleApp(sampleConfig())
        try {
            val store = ClientCoreStore<
                ClientCoreSnapshotData<SampleState, UInt>,
                SampleState,
                UInt,
                SampleEvent,
                AppDispatchOutcome,
                ObserverId,
                CancelEffect,
                SampleException,
                >(SampleAppBinding(app))
            try {
                val initialRevision = store.snapshot.value.revision
                val initialState = store.state.value

                store.dispatch(SampleEvent.LoadItems)

                assertTrue(store.snapshot.value.revision > initialRevision)
                assertNotEquals(initialState, store.state.value)
                assertEquals(store.snapshot.value.state, store.state.value)

                val revisionAfterLoad = store.snapshot.value.revision
                store.dispatch(
                    SampleEvent.ItemsLoaded(
                        listOf(CatalogItem(id = "1", title = "One", completed = false)),
                    ),
                )

                assertTrue(store.snapshot.value.revision > revisionAfterLoad)
                assertEquals(store.snapshot.value.state, store.state.value)
            } finally {
                store.close()
            }
        } finally {
            runCatching { app.closeScreen() }
        }
    }

    @Test
    fun `background thread dispatch on SampleApp updates state StateFlow via observer`() {
        val app = SampleApp(sampleConfig())
        try {
            val store = ClientCoreStore<
                ClientCoreSnapshotData<SampleState, UInt>,
                SampleState,
                UInt,
                SampleEvent,
                AppDispatchOutcome,
                ObserverId,
                CancelEffect,
                SampleException,
                >(SampleAppBinding(app))
            try {
                val initialRevision = store.snapshot.value.revision

                val thread = Thread { store.dispatch(SampleEvent.LoadItems) }
                thread.start()
                thread.join()

                assertTrue(store.snapshot.value.revision > initialRevision)
                assertEquals(store.snapshot.value.state, store.state.value)
            } finally {
                store.close()
            }
        } finally {
            runCatching { app.closeScreen() }
        }
    }

    @Test
    fun `SampleApp SelectItem with empty id throws and sets Domain lastError`() {
        val app = SampleApp(sampleConfig())
        try {
            val store = ClientCoreStore<
                ClientCoreSnapshotData<SampleState, UInt>,
                SampleState,
                UInt,
                SampleEvent,
                AppDispatchOutcome,
                ObserverId,
                CancelEffect,
                SampleException,
                >(SampleAppBinding(app))
            try {
                val thrown = assertThrows(ClientCoreException::class.java) {
                    store.dispatch(SampleEvent.SelectItem(""))
                }

                val error = store.lastError.value
                assertTrue(error is ClientCoreError.Domain<*>, "expected Domain, was $error")
                val domain = error as ClientCoreError.Domain<*>
                assertTrue(domain.error is SampleException.EmptyItemId, "expected EmptyItemId, was ${domain.error}")
                assertSame(domain.error, thrown.clientCoreError.domainError)
            } finally {
                store.close()
            }
        } finally {
            runCatching { app.closeScreen() }
        }
    }

    @Test
    fun `SampleApp closeStore sets isClosed and subsequent dispatch maps to Core ScreenClosed`() {
        val app = SampleApp(sampleConfig())
        try {
            val store = ClientCoreStore<
                ClientCoreSnapshotData<SampleState, UInt>,
                SampleState,
                UInt,
                SampleEvent,
                AppDispatchOutcome,
                ObserverId,
                CancelEffect,
                SampleException,
                >(SampleAppBinding(app))
            try {
                store.closeStore()
                assertTrue(store.isClosed)

                assertThrows(ClientCoreException::class.java) {
                    store.dispatch(SampleEvent.LoadItems)
                }

                val error = store.lastError.value
                assertTrue(error is ClientCoreError.Domain<*>, "expected Domain, was $error")
                val domain = error as ClientCoreError.Domain<*>
                assertTrue(domain.error is SampleException.Core, "expected Core, was ${domain.error}")
                val core = domain.error as SampleException.Core
                assertTrue(core.source is CoreException.ScreenClosed, "expected ScreenClosed, was ${core.source}")
            } finally {
                runCatching { store.close() }
            }
        } finally {
            runCatching { app.closeScreen() }
        }
    }

    @Test
    fun `ItemsApp dispatch updates status and OpenItem with empty id maps to Domain`() {
        val app = ItemsApp(sampleConfig())
        try {
            val store = ClientCoreStore<
                ClientCoreSnapshotData<ItemsState, UInt>,
                ItemsState,
                UInt,
                ItemsEvent,
                ItemsDispatchOutcome,
                ObserverId,
                CancelEffect,
                ItemsException,
                >(ItemsAppBinding(app))
            try {
                store.dispatch(ItemsEvent.LoadList)
                assertEquals(ItemsListStatus.Loading, store.state.value.list)

                store.dispatch(
                    ItemsEvent.ListLoaded(
                        listOf(ItemSummary(id = "1", title = "One", subtitle = "Sub")),
                    ),
                )
                assertTrue(store.state.value.list is ItemsListStatus.Loaded)

                assertThrows(ClientCoreException::class.java) {
                    store.dispatch(ItemsEvent.OpenItem(""))
                }

                val error = store.lastError.value
                assertTrue(error is ClientCoreError.Domain<*>, "expected Domain, was $error")
                val domain = error as ClientCoreError.Domain<*>
                assertTrue(domain.error is ItemsException.EmptyItemId, "expected EmptyItemId, was ${domain.error}")
            } finally {
                store.close()
            }
        } finally {
            runCatching { app.closeScreen() }
        }
    }

    @Test
    fun `types from all three generated packages are compiled and linked`() {
        // uniffi.aid_mvvm_core
        assertTrue(CoreException.ScreenClosed::class.java.name.startsWith("uniffi.aid_mvvm_core"))
        // uniffi.sample_client_core
        assertTrue(SampleApp::class.java.name.startsWith("uniffi.sample_client_core"))
        assertTrue(CatalogItemAlias::class.java.name.startsWith("uniffi.sample_client_core"))
        // uniffi.aid_mvvm_router: at least one generated type from the package is loadable.
        val routerCandidates = listOf(
            "uniffi.aid_mvvm_router.Router",
            "uniffi.aid_mvvm_router.RouterException",
            "uniffi.aid_mvvm_router.Route",
            "uniffi.aid_mvvm_router.RouterState",
            "uniffi.aid_mvvm_router.aid_mvvm_routerKt",
        )
        val loaded = routerCandidates.firstNotNullOfOrNull { name ->
            runCatching { Class.forName(name) }.getOrNull()
        }
        assertTrue(loaded != null, "expected a loadable type from uniffi.aid_mvvm_router, tried $routerCandidates")
        assertTrue(loaded!!.name.startsWith("uniffi.aid_mvvm_router"))
    }
}
