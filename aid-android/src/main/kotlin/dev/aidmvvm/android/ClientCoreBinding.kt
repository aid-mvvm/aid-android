package dev.aidmvvm.android

import kotlin.reflect.KClass

interface ClientCoreSnapshot<State, Revision : Comparable<Revision>> {
    val revision: Revision
    val state: State
    val closed: Boolean
}

data class ClientCoreSnapshotData<State, Revision : Comparable<Revision>>(
    override val revision: Revision,
    override val state: State,
    override val closed: Boolean,
) : ClientCoreSnapshot<State, Revision>

interface ClientCoreBinding<
    Snapshot : ClientCoreSnapshot<State, Revision>,
    State,
    Revision : Comparable<Revision>,
    Event,
    DispatchOutcome,
    ObserverToken,
    CancelEffect,
    Failure : Throwable,
> {
    val failureClass: KClass<Failure>

    fun snapshot(): Snapshot

    fun dispatch(event: Event): DispatchOutcome

    fun addSnapshotObserver(onSnapshot: (Snapshot) -> Unit): ObserverToken

    fun removeSnapshotObserver(token: ObserverToken): Boolean

    fun close(): List<CancelEffect>

    fun mapError(error: Throwable): ClientCoreError<Failure> =
        ClientCoreError.map(error, failureClass)
}
