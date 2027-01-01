package com.aidmvvm.itemssample

import dev.aidmvvm.android.ClientCoreException
import dev.aidmvvm.android.ClientCoreNavigationAdapter
import dev.aidmvvm.android.ClientCoreSnapshotData
import dev.aidmvvm.android.ClientCoreStore
import uniffi.aid_mvvm_core.CancelEffect
import uniffi.aid_mvvm_core.ObserverId
import uniffi.sample_client_core.ItemsApp
import uniffi.sample_client_core.ItemsDispatchOutcome
import uniffi.sample_client_core.ItemsEffect
import uniffi.sample_client_core.ItemsEvent
import uniffi.sample_client_core.ItemsException
import uniffi.aid_mvvm_router.TabId
import uniffi.sample_client_core.ItemsNavigationAction
import uniffi.sample_client_core.ItemsRoute
import uniffi.sample_client_core.ItemsState
import uniffi.sample_client_core.SampleConfig

class ItemsSampleController(
    config: SampleConfig = SampleConfig(
        apiBaseUrl = "https://example.invalid",
        environment = "sample",
        maxItems = 50u,
    ),
    private val transport: BundledSampleTransport = BundledSampleTransport(),
    mode: SampleTransportMode = SampleTransportMode.Success,
    demoTour: DemoTour? = null,
) {
    val demoTour: DemoTour? = demoTour
    private val app: ItemsApp = ItemsApp(demoTour?.config ?: config)
    private val binding: ItemsAppBinding = ItemsAppBinding(app)
    val store: ClientCoreStore<
        ClientCoreSnapshotData<ItemsState, UInt>,
        ItemsState,
        UInt,
        ItemsEvent,
        ItemsDispatchOutcome,
        ObserverId,
        CancelEffect,
        ItemsException,
        > = ClientCoreStore(binding)
    val adapter: ClientCoreNavigationAdapter<
        ClientCoreSnapshotData<ItemsState, UInt>,
        ItemsState,
        UInt,
        ItemsEvent,
        ItemsDispatchOutcome,
        ObserverId,
        CancelEffect,
        ItemsException,
        uniffi.sample_client_core.ItemsRoute,
        ItemsModal,
        uniffi.aid_mvvm_router.TabId,
        ItemsNavigation,
        > = ClientCoreNavigationAdapter(
            store = store,
            navigation = { state: ItemsState -> ItemsNavigation(state.navigation) },
            backEvent = ItemsEvent.Back,
            dismissModalEvent = ItemsEvent.Navigate(ItemsNavigationAction.DismissModal),
        )

    var mode: SampleTransportMode = mode
    var lastTransportMessage: String? = null

    init {
        demoTour?.attach(app) { store.refreshSnapshot() }
    }

    fun loadList(executeEffects: Boolean = true) {
        val tour = demoTour
        if (tour != null) {
            tour.acceptUiEvent(ItemsEvent.LoadList)
            return
        }
        val outcome = store.dispatch(ItemsEvent.LoadList)
        if (executeEffects) {
            executeOutcomeEffects(outcome)
        }
    }

    fun openItem(itemId: String, executeEffects: Boolean = true) {
        val tour = demoTour
        if (tour != null) {
            tour.acceptUiEvent(ItemsEvent.OpenItem(itemId))
            return
        }
        val outcome = store.dispatch(ItemsEvent.OpenItem(itemId))
        if (executeEffects) {
            executeOutcomeEffects(outcome)
        }
    }

    fun retryDetail(itemId: String, executeEffects: Boolean = true) {
        val tour = demoTour
        if (tour != null) {
            tour.acceptUiEvent(ItemsEvent.LoadDetail(itemId))
            return
        }
        val outcome = store.dispatch(ItemsEvent.LoadDetail(itemId))
        if (executeEffects) {
            executeOutcomeEffects(outcome)
        }
    }

    fun goHome(executeEffects: Boolean = true) {
        val tour = demoTour
        if (tour != null) {
            tour.acceptUiEvent(ItemsEvent.SelectTab(TabId("home")))
            return
        }
        val outcome = store.dispatch(ItemsEvent.SelectTab(TabId("home")))
        if (executeEffects) {
            executeOutcomeEffects(outcome)
        }
    }

    fun dismissModal(executeEffects: Boolean = true) {
        val tour = demoTour
        if (tour != null) {
            tour.acceptUiEvent(ItemsEvent.Navigate(ItemsNavigationAction.DismissModal))
            return
        }
        val outcome = store.dispatch(ItemsEvent.Navigate(ItemsNavigationAction.DismissModal))
        if (executeEffects) {
            executeOutcomeEffects(outcome)
        }
    }

    fun goBack() {
        val tour = demoTour
        if (tour != null) {
            val next = tour.nextInput()
            val nextKind = next?.optString("kind")
            val nextEventKind = if (nextKind == "event") next.optJSONObject("event")?.optString("kind") else null
            if (nextEventKind == "select_tab") {
                val tabId = next?.optJSONObject("event")?.optJSONObject("tab_id")?.optString("value")
                if (tabId == "home") {
                    tour.acceptUiEvent(ItemsEvent.SelectTab(TabId("home")))
                    return
                }
            }
            tour.acceptUiEvent(ItemsEvent.Back)
            return
        }
        try {
            val navigation = store.state.value.navigation
            val isDetailTabRoot = navigation.activeStack.size <= 1 &&
                navigation.modals.isEmpty() &&
                navigation.currentRoute is ItemsRoute.Detail
            val outcome = if (isDetailTabRoot) {
                store.dispatch(ItemsEvent.SelectTab(TabId("home")))
            } else {
                store.dispatch(ItemsEvent.Back)
            }
            executeOutcomeEffects(outcome)
        } catch (e: ClientCoreException) {
            // Ignore back navigation failures.
        }
    }

    fun openDeepLink(url: String, executeEffects: Boolean = true) {
        val tour = demoTour
        if (tour != null) {
            tour.acceptUiEvent(ItemsEvent.OpenDeepLink(url))
            return
        }
        val normalizedURL = when {
            url == "aid://items" || url == "aid://items/" -> "https://example.com/items"
            url.startsWith("aid://items") -> {
                "https://example.com/items" + url.removePrefix("aid://items")
            }
            else -> url
        }
        val outcome = store.dispatch(ItemsEvent.OpenDeepLink(normalizedURL))
        if (executeEffects) {
            executeOutcomeEffects(outcome)
        }
    }

    private fun executeOutcomeEffects(outcome: ItemsDispatchOutcome) {
        val cancelledIds = outcome.cancelledEffects.map { it.effectId.value }.toSet()
        val pending = outcome.effects.filter { effect ->
            val effectId = when (effect) {
                is ItemsEffect.FetchList -> effect.effectId.value
                is ItemsEffect.FetchDetail -> effect.effectId.value
            }
            effectId !in cancelledIds
        }
        executeEffects(pending)
    }

    fun executeEffects(effects: List<ItemsEffect>) {
        for (effect in effects) {
            when (effect) {
                is ItemsEffect.FetchList -> {
                    val response = transport.execute(effect.request, mode)
                    if (response.status in 200u..299u) {
                        val outcome = binding.submitApiResponse(effect.effectId, response)
                        store.refreshSnapshot()
                        executeOutcomeEffects(outcome)
                    } else {
                        val message = "Unable to load items (HTTP ${response.status})."
                        lastTransportMessage = message
                        val outcome = binding.submitEffectResult(
                            effect.effectId,
                            ItemsEvent.ListLoadFailed(message),
                        )
                        store.refreshSnapshot()
                        executeOutcomeEffects(outcome)
                    }
                }
                is ItemsEffect.FetchDetail -> {
                    val response = transport.execute(effect.request, mode)
                    if (response.status in 200u..299u) {
                        val outcome = binding.submitApiResponse(effect.effectId, response)
                        store.refreshSnapshot()
                        executeOutcomeEffects(outcome)
                    } else {
                        val message = "Unable to load item (HTTP ${response.status})."
                        lastTransportMessage = message
                        val outcome = binding.submitEffectResult(
                            effect.effectId,
                            ItemsEvent.DetailLoadFailed(effect.itemId, message),
                        )
                        store.refreshSnapshot()
                        executeOutcomeEffects(outcome)
                    }
                }
            }
        }
    }

    fun close(): List<CancelEffect> {
        val effects = store.closeStore()
        app.close()
        return effects
    }
}
