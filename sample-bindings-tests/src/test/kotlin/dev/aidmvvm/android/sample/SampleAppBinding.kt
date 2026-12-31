package dev.aidmvvm.android.sample

import dev.aidmvvm.android.ClientCoreBinding
import dev.aidmvvm.android.ClientCoreSnapshotData
import uniffi.aid_mvvm_core.CancelEffect
import uniffi.aid_mvvm_core.ObserverId
import uniffi.sample_client_core.AppDispatchOutcome
import uniffi.sample_client_core.AppSnapshot
import uniffi.sample_client_core.AppStateObserver
import uniffi.sample_client_core.SampleApp
import uniffi.sample_client_core.SampleEvent
import uniffi.sample_client_core.SampleException
import uniffi.sample_client_core.SampleState

class SampleAppBinding(
    private val app: SampleApp,
) : ClientCoreBinding<
    ClientCoreSnapshotData<SampleState, UInt>,
    SampleState,
    UInt,
    SampleEvent,
    AppDispatchOutcome,
    ObserverId,
    CancelEffect,
    SampleException,
    > {

    override val failureClass = SampleException::class

    override fun snapshot(): ClientCoreSnapshotData<SampleState, UInt> {
        val incoming = app.snapshot()
        return ClientCoreSnapshotData(incoming.revision, incoming.state, incoming.closed)
    }

    override fun dispatch(event: SampleEvent): AppDispatchOutcome = app.dispatch(event)

    override fun addSnapshotObserver(onSnapshot: (ClientCoreSnapshotData<SampleState, UInt>) -> Unit): ObserverId {
        val observer = object : AppStateObserver {
            override fun onSnapshot(snapshot: AppSnapshot) {
                onSnapshot(ClientCoreSnapshotData(snapshot.revision, snapshot.state, snapshot.closed))
            }
        }
        return app.addObserver(observer)
    }

    override fun removeSnapshotObserver(token: ObserverId): Boolean = app.removeObserver(token)

    override fun close(): List<CancelEffect> = app.closeScreen()
}
