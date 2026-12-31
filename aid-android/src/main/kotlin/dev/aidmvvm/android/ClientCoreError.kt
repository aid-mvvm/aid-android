package dev.aidmvvm.android

import kotlin.reflect.KClass

sealed class ClientCoreError<out DomainError : Throwable> {

    data class Domain<out DomainError : Throwable>(
        val error: DomainError,
    ) : ClientCoreError<DomainError>()

    data class Unmapped(
        val detail: String,
        val cause: Throwable? = null,
    ) : ClientCoreError<Nothing>()

    val domainError: DomainError?
        get() = (this as? Domain)?.error

    val message: String
        get() = (this as? Domain)?.let {
            it.error.message?.takeIf(String::isNotBlank) ?: it.error.toString()
        } ?: (this as Unmapped).detail

    val underlyingCause: Throwable?
        get() = (this as? Domain)?.error ?: (this as Unmapped).cause

    companion object {
        fun <DomainError : Throwable> map(
            error: Throwable,
            domainErrorClass: KClass<DomainError>,
        ): ClientCoreError<DomainError> {
            if (error is ClientCoreException) {
                return mapFromClientCoreError(error.clientCoreError, domainErrorClass, error)
            }
            if (domainErrorClass.isInstance(error)) {
                @Suppress("UNCHECKED_CAST")
                return Domain(error as DomainError)
            }
            return Unmapped(
                error.message?.takeIf(String::isNotBlank) ?: error.toString(),
                error,
            )
        }

        private fun <DomainError : Throwable> mapFromClientCoreError(
            inner: ClientCoreError<*>,
            domainErrorClass: KClass<DomainError>,
            wrapper: Throwable,
        ): ClientCoreError<DomainError> {
            val domainError = (inner as? Domain<*>)?.error
            if (domainError == null) {
                // Already an Unmapped error; Nothing is a subtype of any DomainError.
                @Suppress("UNCHECKED_CAST")
                return inner as ClientCoreError<DomainError>
            }
            if (domainErrorClass.isInstance(domainError)) {
                @Suppress("UNCHECKED_CAST")
                return inner as ClientCoreError<DomainError>
            }
            return Unmapped(inner.message, inner.underlyingCause ?: wrapper)
        }

        inline fun <reified DomainError : Throwable> map(
            error: Throwable,
        ): ClientCoreError<DomainError> = map(error, DomainError::class)
    }
}

class ClientCoreException(
    val clientCoreError: ClientCoreError<Throwable>,
) : Exception(clientCoreError.message, clientCoreError.underlyingCause)
