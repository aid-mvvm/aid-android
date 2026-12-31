package dev.aidmvvm.android

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class ClientCoreStore<
    Snapshot : ClientCoreSnapshot<State, Revision>,
    State,
    Revision : Comparable<Revision>,
    Event,
    DispatchOutcome,
    ObserverToken,
    CancelEffect,
    Failure : Throwable,
>(
    private val binding: ClientCoreBinding<
        Snapshot, State, Revision, Event, DispatchOutcome, ObserverToken, CancelEffect, Failure>,
) : AutoCloseable {

    private val lock = Any()

    private val _snapshot: MutableStateFlow<Snapshot>
    private val _state: MutableStateFlow<State>
    private val _lastError = MutableStateFlow<ClientCoreError<Failure>?>(null)

    private var observerToken: ObserverToken? = null
    private var observerRemoved = false

    val snapshot: StateFlow<Snapshot>
        get() = _snapshot

    val state: StateFlow<State>
        get() = _state

    val lastError: StateFlow<ClientCoreError<Failure>?>
        get() = _lastError

    val currentSnapshot: Snapshot
        get() = synchronized(lock) { _snapshot.value }

    val currentState: State
        get() = synchronized(lock) { _state.value }

    val revision: Revision
        get() = currentSnapshot.revision

    val isClosed: Boolean
        get() = currentSnapshot.closed

    init {
        val initial = binding.snapshot()
        _snapshot = MutableStateFlow(initial)
        _state = MutableStateFlow(initial.state)
        observerToken = binding.addSnapshotObserver { incoming ->
            applySnapshot(incoming)
        }
    }

    fun dispatch(event: Event): DispatchOutcome {
        return try {
            val outcome = binding.dispatch(event)
            _lastError.value = null
            applySnapshot(binding.snapshot())
            outcome
        } catch (t: Throwable) {
            val mapped = binding.mapError(t)
            _lastError.value = mapped
            throw ClientCoreException(mapped)
        }
    }

    fun clearError() {
        _lastError.value = null
    }

    fun refreshSnapshot() {
        applySnapshot(binding.snapshot())
    }

    fun closeStore(): List<CancelEffect> {
        val effects = binding.close()
        val token = synchronized(lock) {
            if (observerRemoved) {
                null
            } else {
                observerRemoved = true
                observerToken
            }
        }
        if (token != null) {
            binding.removeSnapshotObserver(token)
        }
        applySnapshot(binding.snapshot())
        return effects
    }

    override fun close() {
        closeStore()
    }

    fun applySnapshot(incoming: Snapshot) {
        synchronized(lock) {
            val current = _snapshot.value
            if (incoming.revision > current.revision ||
                (incoming.revision == current.revision && incoming != current)
            ) {
                _snapshot.value = incoming
                _state.value = incoming.state
            }
        }
    }
}
