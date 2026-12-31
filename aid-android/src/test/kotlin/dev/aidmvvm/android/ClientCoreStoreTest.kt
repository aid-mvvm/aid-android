package dev.aidmvvm.android

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

data class FakeSnapshot(
    override val revision: Long,
    override val state: Int,
    override val closed: Boolean = false,
) : ClientCoreSnapshot<Int, Long>

class FakeBinding :
    ClientCoreBinding<FakeSnapshot, Int, Long, String, String, Int, String, DomainFailure> {

    override val failureClass = DomainFailure::class

    var current: FakeSnapshot = FakeSnapshot(revision = 1L, state = 10)
    var dispatchError: Throwable? = null
    var closeEffects: List<String> = listOf("cancel-1", "cancel-2")
    var removeCount: Int = 0

    private val observers = mutableMapOf<Int, (FakeSnapshot) -> Unit>()
    private var nextToken: Int = 1

    override fun snapshot(): FakeSnapshot = current

    override fun dispatch(event: String): String {
        dispatchError?.let { throw it }
        current = current.copy(revision = current.revision + 1, state = current.state + 1)
        return "outcome:$event"
    }

    override fun addSnapshotObserver(onSnapshot: (FakeSnapshot) -> Unit): Int {
        val token = nextToken++
        observers[token] = onSnapshot
        return token
    }

    override fun removeSnapshotObserver(token: Int): Boolean {
        removeCount++
        return observers.remove(token) != null
    }

    override fun close(): List<String> {
        current = current.copy(closed = true)
        return closeEffects
    }

    fun push(snapshot: FakeSnapshot) {
        current = snapshot
        observers.values.toList().forEach { it(snapshot) }
    }
}

class ClientCoreStoreTest {

    private fun createStore(binding: FakeBinding = FakeBinding()): Pair<FakeBinding, ClientCoreStore<FakeSnapshot, Int, Long, String, String, Int, String, DomainFailure>> {
        return binding to ClientCoreStore(binding)
    }

    @Test
    fun `initial snapshot and state are exposed via StateFlow`() {
        val (_, store) = createStore()

        assertEquals(FakeSnapshot(1L, 10), store.snapshot.value)
        assertEquals(10, store.state.value)
        assertEquals(FakeSnapshot(1L, 10), store.currentSnapshot)
        assertEquals(10, store.currentState)
        assertEquals(1L, store.revision)
        assertFalse(store.isClosed)
        assertNull(store.lastError.value)
    }

    @Test
    fun `dispatch updates snapshot and state and returns outcome`() {
        val (_, store) = createStore()

        val outcome = store.dispatch("increment")

        assertEquals("outcome:increment", outcome)
        assertEquals(FakeSnapshot(2L, 11), store.snapshot.value)
        assertEquals(11, store.state.value)
        assertEquals(2L, store.revision)
        assertNull(store.lastError.value)
    }

    @Test
    fun `observer pushed snapshot updates StateFlow`() {
        val (binding, store) = createStore()

        binding.push(FakeSnapshot(2L, 20))

        assertEquals(FakeSnapshot(2L, 20), store.snapshot.value)
        assertEquals(20, store.state.value)
    }

    @Test
    fun `observer pushed snapshot from background thread updates StateFlow`() {
        val (binding, store) = createStore()

        val thread = Thread { binding.push(FakeSnapshot(2L, 42)) }
        thread.start()
        thread.join()

        assertEquals(FakeSnapshot(2L, 42), store.snapshot.value)
        assertEquals(42, store.state.value)
    }

    @Test
    fun `stale older revision is ignored`() {
        val (binding, store) = createStore()
        binding.push(FakeSnapshot(2L, 20))

        binding.push(FakeSnapshot(1L, 99))

        assertEquals(FakeSnapshot(2L, 20), store.snapshot.value)
        assertEquals(20, store.state.value)
    }

    @Test
    fun `identical same-revision snapshot is ignored`() {
        val (binding, store) = createStore()

        binding.push(FakeSnapshot(1L, 10))

        assertEquals(FakeSnapshot(1L, 10), store.snapshot.value)
        assertEquals(10, store.state.value)
    }

    @Test
    fun `changed same-revision snapshot is applied`() {
        val (binding, store) = createStore()

        binding.push(FakeSnapshot(1L, 11))

        assertEquals(FakeSnapshot(1L, 11), store.snapshot.value)
        assertEquals(11, store.state.value)
    }

    @Test
    fun `domain error sets lastError and throws ClientCoreException`() {
        val (binding, store) = createStore()
        val failure = DomainFailure("domain boom")
        binding.dispatchError = failure

        val thrown = assertThrows(ClientCoreException::class.java) { store.dispatch("fail") }

        assertInstanceOf(ClientCoreError.Domain::class.java, thrown.clientCoreError)
        assertSame(failure, thrown.clientCoreError.domainError)
        assertSame(failure, thrown.cause)
        assertEquals("domain boom", thrown.message)
        assertInstanceOf(ClientCoreError.Domain::class.java, store.lastError.value)
        assertSame(failure, store.lastError.value?.domainError)
    }

    @Test
    fun `unmapped error sets lastError and throws ClientCoreException`() {
        val (binding, store) = createStore()
        val failure = IllegalStateException("unexpected boom")
        binding.dispatchError = failure

        val thrown = assertThrows(ClientCoreException::class.java) { store.dispatch("fail") }

        val unmapped = assertInstanceOf(ClientCoreError.Unmapped::class.java, thrown.clientCoreError)
        assertEquals("unexpected boom", unmapped.detail)
        assertSame(failure, unmapped.cause)
        assertNull(thrown.clientCoreError.domainError)
        assertInstanceOf(ClientCoreError.Unmapped::class.java, store.lastError.value)
    }

    @Test
    fun `clearError clears lastError`() {
        val (binding, store) = createStore()
        binding.dispatchError = DomainFailure("boom")
        assertThrows(ClientCoreException::class.java) { store.dispatch("fail") }
        assertTrue(store.lastError.value != null)

        store.clearError()

        assertNull(store.lastError.value)
    }

    @Test
    fun `successful dispatch clears lastError`() {
        val (binding, store) = createStore()
        binding.dispatchError = DomainFailure("boom")
        assertThrows(ClientCoreException::class.java) { store.dispatch("fail") }
        assertTrue(store.lastError.value != null)

        binding.dispatchError = null
        val outcome = store.dispatch("ok")

        assertEquals("outcome:ok", outcome)
        assertNull(store.lastError.value)
    }

    @Test
    fun `refreshSnapshot pulls latest state`() {
        val (binding, store) = createStore()
        binding.current = FakeSnapshot(5L, 50)

        store.refreshSnapshot()

        assertEquals(FakeSnapshot(5L, 50), store.snapshot.value)
        assertEquals(50, store.state.value)
    }

    @Test
    fun `closeStore returns effects unregisters observer and updates isClosed`() {
        val (binding, store) = createStore()

        val effects = store.closeStore()

        assertEquals(listOf("cancel-1", "cancel-2"), effects)
        assertEquals(1, binding.removeCount)
        assertTrue(store.isClosed)
        assertTrue(store.snapshot.value.closed)
    }

    @Test
    fun `closeStore called twice only unregisters once`() {
        val (binding, store) = createStore()

        store.closeStore()
        store.closeStore()

        assertEquals(1, binding.removeCount)
        assertTrue(store.isClosed)
    }

    @Test
    fun `close delegates to closeStore`() {
        val (binding, store) = createStore()

        store.close()

        assertEquals(1, binding.removeCount)
        assertTrue(store.isClosed)
    }

    @Test
    fun `observer no longer updates store after close`() {
        val (binding, store) = createStore()
        store.closeStore()
        val snapshotAfterClose = store.snapshot.value

        binding.push(FakeSnapshot(10L, 100))

        assertEquals(snapshotAfterClose, store.snapshot.value)
    }
}
