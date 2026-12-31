package com.aidmvvm.itemssample

import dev.aidmvvm.android.ClientCoreBinding
import dev.aidmvvm.android.ClientCoreSnapshotData
import uniffi.aid_mvvm_core.ApiResponse
import uniffi.aid_mvvm_core.CancelEffect
import uniffi.aid_mvvm_core.EffectId
import uniffi.aid_mvvm_core.ObserverId
import uniffi.sample_client_core.ItemsApp
import uniffi.sample_client_core.ItemsDispatchOutcome
import uniffi.sample_client_core.ItemsEvent
import uniffi.sample_client_core.ItemsException
import uniffi.sample_client_core.ItemsSnapshot
import uniffi.sample_client_core.ItemsState
import uniffi.sample_client_core.ItemsStateObserver

class ItemsAppBinding(
    private val app: ItemsApp,
) : ClientCoreBinding<
    ClientCoreSnapshotData<ItemsState, UInt>,
    ItemsState,
    UInt,
    ItemsEvent,
    ItemsDispatchOutcome,
    ObserverId,
    CancelEffect,
    ItemsException,
    > {

    override val failureClass = ItemsException::class

    override fun snapshot(): ClientCoreSnapshotData<ItemsState, UInt> {
        val incoming = app.snapshot()
        return ClientCoreSnapshotData(incoming.revision, incoming.state, incoming.closed)
    }

    override fun dispatch(event: ItemsEvent): ItemsDispatchOutcome = app.dispatch(event)

    override fun addSnapshotObserver(onSnapshot: (ClientCoreSnapshotData<ItemsState, UInt>) -> Unit): ObserverId {
        val observer = object : ItemsStateObserver {
            override fun onSnapshot(snapshot: ItemsSnapshot) {
                onSnapshot(ClientCoreSnapshotData(snapshot.revision, snapshot.state, snapshot.closed))
            }
        }
        return app.addObserver(observer)
    }

    override fun removeSnapshotObserver(token: ObserverId): Boolean = app.removeObserver(token)

    override fun close(): List<CancelEffect> = app.closeScreen()

    fun submitApiResponse(effectId: EffectId, response: ApiResponse): ItemsDispatchOutcome =
        app.submitApiResponse(effectId, response)

    fun submitEffectResult(effectId: EffectId, event: ItemsEvent): ItemsDispatchOutcome =
        app.submitEffectResult(effectId, event)
}
