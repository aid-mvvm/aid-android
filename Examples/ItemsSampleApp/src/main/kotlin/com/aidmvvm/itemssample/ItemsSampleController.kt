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
import uniffi.sample_client_core.ItemsNavigationAction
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
) {
    private val app: ItemsApp = ItemsApp(config)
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

    fun loadList(executeEffects: Boolean = true) {
        val outcome = store.dispatch(ItemsEvent.LoadList)
        if (executeEffects) {
            executeEffects(outcome.effects)
        }
    }

    fun openItem(itemId: String, executeEffects: Boolean = true) {
        val outcome = store.dispatch(ItemsEvent.OpenItem(itemId))
        if (executeEffects) {
            executeEffects(outcome.effects)
        }
    }

    fun retryDetail(itemId: String, executeEffects: Boolean = true) {
        val outcome = store.dispatch(ItemsEvent.LoadDetail(itemId))
        if (executeEffects) {
            executeEffects(outcome.effects)
        }
    }

    fun goBack() {
        try {
            store.dispatch(ItemsEvent.Back)
        } catch (e: ClientCoreException) {
            // Ignore back navigation failures.
        }
    }

    fun openDeepLink(url: String, executeEffects: Boolean = true) {
        val normalizedURL = if (url.startsWith("aid://items")) {
            "https://example.com/items" + url.removePrefix("aid://items")
        } else {
            url
        }
        val outcome = store.dispatch(ItemsEvent.OpenDeepLink(normalizedURL))
        if (executeEffects) {
            executeEffects(outcome.effects)
        }
    }

    fun executeEffects(effects: List<ItemsEffect>) {
        for (effect in effects) {
            when (effect) {
                is ItemsEffect.FetchList -> {
                    val response = transport.execute(effect.request, mode)
                    if (response.status in 200u..299u) {
                        val outcome = binding.submitApiResponse(effect.effectId, response)
                        store.refreshSnapshot()
                        executeEffects(outcome.effects)
                    } else {
                        val message = "Unable to load items (HTTP ${response.status})."
                        lastTransportMessage = message
                        val outcome = binding.submitEffectResult(
                            effect.effectId,
                            ItemsEvent.ListLoadFailed(message),
                        )
                        store.refreshSnapshot()
                        executeEffects(outcome.effects)
                    }
                }
                is ItemsEffect.FetchDetail -> {
                    val response = transport.execute(effect.request, mode)
                    if (response.status in 200u..299u) {
                        val outcome = binding.submitApiResponse(effect.effectId, response)
                        store.refreshSnapshot()
                        executeEffects(outcome.effects)
                    } else {
                        val message = "Unable to load item (HTTP ${response.status})."
                        lastTransportMessage = message
                        val outcome = binding.submitEffectResult(
                            effect.effectId,
                            ItemsEvent.DetailLoadFailed(effect.itemId, message),
                        )
                        store.refreshSnapshot()
                        executeEffects(outcome.effects)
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
