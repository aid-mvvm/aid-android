package com.aidmvvm.itemssample

import uniffi.aid_mvvm_core.ApiRequest
import uniffi.aid_mvvm_core.ApiResponse
import uniffi.aid_mvvm_core.Header

enum class SampleTransportMode {
    Success,
    Empty,
    Error,
}

class BundledSampleTransport {

    fun execute(request: ApiRequest, mode: SampleTransportMode): ApiResponse {
        if (mode == SampleTransportMode.Error) {
            return ApiResponse(
                effectId = request.effectId,
                status = 503u,
                headers = listOf(Header(name = "content-type", value = "application/json")),
                body = """{"error":"Service unavailable"}""".toByteArray(Charsets.UTF_8),
            )
        }

        val path = request.path.substringBefore('?')

        if (path == "/items") {
            if (mode == SampleTransportMode.Empty) {
                return ApiResponse(
                    effectId = request.effectId,
                    status = 200u,
                    headers = listOf(Header(name = "content-type", value = "application/json")),
                    body = "[]".toByteArray(Charsets.UTF_8),
                )
            }
            return ApiResponse(
                effectId = request.effectId,
                status = 200u,
                headers = listOf(Header(name = "content-type", value = "application/json")),
                body = listJson.toByteArray(Charsets.UTF_8),
            )
        }

        if (path.startsWith("/items/")) {
            val itemId = path.removePrefix("/items/")
            val detailJson = detailJsonById[itemId]
            if (detailJson != null) {
                return ApiResponse(
                    effectId = request.effectId,
                    status = 200u,
                    headers = listOf(Header(name = "content-type", value = "application/json")),
                    body = detailJson.toByteArray(Charsets.UTF_8),
                )
            }
            return notFound(request)
        }

        return notFound(request)
    }

    private fun notFound(request: ApiRequest): ApiResponse {
        return ApiResponse(
            effectId = request.effectId,
            status = 404u,
            headers = listOf(Header(name = "content-type", value = "application/json")),
            body = """{"error":"Not found"}""".toByteArray(Charsets.UTF_8),
        )
    }

    private companion object {
        private const val listJson =
            """[{"id":"item-1","title":"Sample Item 1","subtitle":"First sample item"},{"id":"item-2","title":"Sample Item 2","subtitle":"Second sample item"},{"id":"item-3","title":"Sample Item 3","subtitle":"Third sample item"}]"""

        private val detailJsonById: Map<String, String> = mapOf(
            "item-1" to """{"id":"item-1","title":"Sample Item 1","subtitle":"First sample item","body":"This is the detailed body for sample item 1."}""",
            "item-2" to """{"id":"item-2","title":"Sample Item 2","subtitle":"Second sample item","body":"This is the detailed body for sample item 2."}""",
            "item-3" to """{"id":"item-3","title":"Sample Item 3","subtitle":"Third sample item","body":"This is the detailed body for sample item 3."}""",
        )
    }
}
