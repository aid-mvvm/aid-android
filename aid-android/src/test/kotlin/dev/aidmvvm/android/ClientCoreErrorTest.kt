package dev.aidmvvm.android

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DomainFailure(message: String? = null, cause: Throwable? = null) : RuntimeException(message, cause)

class OtherFailure(message: String? = null, cause: Throwable? = null) : RuntimeException(message, cause)

class ClientCoreErrorTest {

    @Test
    fun `map returns Domain for matching domain error`() {
        val error = DomainFailure("bad input")

        val mapped = ClientCoreError.map<DomainFailure>(error)

        val domain = assertInstanceOf(ClientCoreError.Domain::class.java, mapped)
        assertSame(error, domain.error)
        assertSame(error, mapped.domainError)
        assertEquals("bad input", mapped.message)
        assertSame(error, mapped.underlyingCause)
    }

    @Test
    fun `map returns Domain using explicit class`() {
        val error = DomainFailure("explicit")

        val mapped = ClientCoreError.map(error, DomainFailure::class)

        assertInstanceOf(ClientCoreError.Domain::class.java, mapped)
        assertSame(error, mapped.domainError)
    }

    @Test
    fun `map returns Unmapped for non-domain exception`() {
        val error = IllegalStateException("unexpected")

        val mapped = ClientCoreError.map<DomainFailure>(error)

        val unmapped = assertInstanceOf(ClientCoreError.Unmapped::class.java, mapped)
        assertEquals("unexpected", unmapped.detail)
        assertSame(error, unmapped.cause)
        assertNull(mapped.domainError)
        assertEquals("unexpected", mapped.message)
        assertSame(error, mapped.underlyingCause)
    }

    @Test
    fun `map returns Unmapped for exception with null message`() {
        val error = IllegalStateException()

        val mapped = ClientCoreError.map<DomainFailure>(error)

        val unmapped = assertInstanceOf(ClientCoreError.Unmapped::class.java, mapped)
        assertEquals(error.toString(), unmapped.detail)
        assertSame(error, unmapped.cause)
    }

    @Test
    fun `map returns Domain for blank-message domain error and message falls back to toString`() {
        val error = DomainFailure("")

        val mapped = ClientCoreError.map<DomainFailure>(error)

        assertInstanceOf(ClientCoreError.Domain::class.java, mapped)
        assertSame(error, mapped.domainError)
        assertTrue(mapped.message.isNotBlank())
        assertEquals(error.toString(), mapped.message)
        assertSame(error, mapped.underlyingCause)
    }

    @Test
    fun `map returns Domain for whitespace-message domain error and message falls back to toString`() {
        val error = DomainFailure("   ")

        val mapped = ClientCoreError.map<DomainFailure>(error)

        assertInstanceOf(ClientCoreError.Domain::class.java, mapped)
        assertEquals(error.toString(), mapped.message)
    }

    @Test
    fun `map unwraps ClientCoreException containing matching domain error`() {
        val original = DomainFailure("wrapped")
        val wrapped = ClientCoreException(ClientCoreError.map<Throwable>(original))

        val mapped = ClientCoreError.map<DomainFailure>(wrapped)

        assertInstanceOf(ClientCoreError.Domain::class.java, mapped)
        assertSame(original, mapped.domainError)
        assertEquals("wrapped", mapped.message)
    }

    @Test
    fun `map unwraps ClientCoreException containing unmapped error`() {
        val original = IllegalStateException("still unmapped")
        val wrapped = ClientCoreException(ClientCoreError.map<Throwable>(original))

        val mapped = ClientCoreError.map<DomainFailure>(wrapped)

        val unmapped = assertInstanceOf(ClientCoreError.Unmapped::class.java, mapped)
        assertEquals("still unmapped", unmapped.detail)
        assertSame(original, unmapped.cause)
        assertNull(mapped.domainError)
    }

    @Test
    fun `map unwraps ClientCoreException containing non-matching domain error as Unmapped`() {
        val original = OtherFailure("other")
        val wrapped = ClientCoreException(ClientCoreError.map<Throwable>(original))

        val mapped = ClientCoreError.map<DomainFailure>(wrapped)

        val unmapped = assertInstanceOf(ClientCoreError.Unmapped::class.java, mapped)
        assertEquals("other", unmapped.detail)
        assertSame(original, unmapped.cause)
        assertNull(mapped.domainError)
    }

    @Test
    fun `map returns Unmapped for domain error of different type`() {
        val error = OtherFailure("other type")

        val mapped = ClientCoreError.map<DomainFailure>(error)

        assertInstanceOf(ClientCoreError.Unmapped::class.java, mapped)
        assertNull(mapped.domainError)
    }

    @Test
    fun `ClientCoreException exposes message and cause from wrapped error`() {
        val original = DomainFailure("cause me")
        val exception = ClientCoreException(ClientCoreError.map<Throwable>(original))

        assertEquals("cause me", exception.message)
        assertSame(original, exception.cause)
        assertSame(original, exception.clientCoreError.domainError)
    }

    @Test
    fun `ClientCoreException for unmapped error exposes detail and cause`() {
        val original = IllegalStateException("detail me")
        val exception = ClientCoreException(ClientCoreError.map<Throwable>(original))

        assertEquals("detail me", exception.message)
        assertSame(original, exception.cause)
    }
}
