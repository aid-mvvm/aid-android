package dev.aidmvvm.android.sample

import dev.aidmvvm.android.ClientCoreError
import dev.aidmvvm.android.ClientCoreException
import dev.aidmvvm.android.ClientCoreSnapshotData
import dev.aidmvvm.android.ClientCoreStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.fail
import uniffi.aid_mvvm_core.ApiMethod
import uniffi.aid_mvvm_core.ApiRequest
import uniffi.aid_mvvm_core.ApiResponse
import uniffi.aid_mvvm_core.CancelEffect
import uniffi.aid_mvvm_core.CoreException
import uniffi.aid_mvvm_core.EffectId
import uniffi.aid_mvvm_core.Header
import uniffi.aid_mvvm_core.ObserverId
import uniffi.aid_mvvm_router.DeepLinkException
import uniffi.aid_mvvm_router.ModalPresentation
import uniffi.aid_mvvm_router.RouterException
import uniffi.aid_mvvm_router.SerializedRoute
import uniffi.aid_mvvm_router.TabId
import uniffi.sample_client_core.ItemDetail
import uniffi.sample_client_core.ItemDetailStatus
import uniffi.sample_client_core.ItemSummary
import uniffi.sample_client_core.ItemsApp
import uniffi.sample_client_core.ItemsDispatchOutcome
import uniffi.sample_client_core.ItemsEffect
import uniffi.sample_client_core.ItemsEvent
import uniffi.sample_client_core.ItemsException
import uniffi.sample_client_core.ItemsListStatus
import uniffi.sample_client_core.ItemsModalEntry
import uniffi.sample_client_core.ItemsNavigationAction
import uniffi.sample_client_core.ItemsNavigationState
import uniffi.sample_client_core.ItemsRoute
import uniffi.sample_client_core.ItemsDocumentTab
import uniffi.sample_client_core.ItemsState
import uniffi.sample_client_core.ItemsTabWorkspace
import uniffi.sample_client_core.SampleConfig
import java.io.File
import java.security.MessageDigest

class ItemsFixtureConformanceTest {

    @Test
    fun replaysAllItemsFixtures() {
        val fixturesDir = locateFixturesDir()
        val fixtureFiles = fixturesDir.listFiles { file -> file.isFile && file.extension == "json" }
            ?.sortedBy { it.name }
            .orEmpty()
        assertTrue(fixtureFiles.isNotEmpty(), "No JSON fixtures found in $fixturesDir")

        val hashesBefore = fixtureFiles.associate { it.name to sha256(it) }
        val failures = mutableListOf<String>()

        for (file in fixtureFiles) {
            try {
                replayFixture(file)
            } catch (t: Throwable) {
                failures += file.nameWithoutExtension
                System.err.println("Fixture ${file.name} failed: ${t.message}")
            }
        }

        val hashesAfter = fixtureFiles.associate { it.name to sha256(it) }
        assertEquals(hashesBefore, hashesAfter, "Fixture files must not be modified by the tests")

        if (failures.isNotEmpty()) {
            fail("Failing fixtures: ${failures.joinToString(", ")}")
        }
    }

    private fun replayFixture(file: File) {
        val fixture = JsonParser(file.readText()).parseValue()
        val name = fixture.getString("name") ?: file.nameWithoutExtension
        val config = parseConfig(fixture.get("config"))
        val app = ItemsApp(config)
        val binding = ItemsAppBinding(app)
        val store = ClientCoreStore(binding)
        var storeClosed = false
        try {
            val initialState = fixture.get("initial_state")
            val initialNavigation = fixture.get("initial_navigation")
            if (initialState != null) {
                checkEqual(name, -1, "initial state", initialState, toJson(store.currentState))
            }
            if (initialNavigation != null) {
                checkEqual(name, -1, "initial navigation", initialNavigation, toJson(store.currentState.navigation))
            }

            val steps = fixture.get("steps")?.asArr().orEmpty()
            for ((index, step) in steps.withIndex()) {
                val label = step.getString("label") ?: "step $index"
                val result = runStep(store, app, binding, step.get("input")?.asObj() ?: emptyMap())
                if (result.closed) storeClosed = true
                val expected = step.get("expected")?.asObj() ?: emptyMap()
                compareExpected(name, index, label, expected, result)
            }
        } finally {
            if (!storeClosed) {
                runCatching { store.close() }
            }
            runCatching { app.destroy() }
        }
    }

    private fun runStep(
        store: ClientCoreStore<ClientCoreSnapshotData<ItemsState, UInt>, ItemsState, UInt, ItemsEvent, ItemsDispatchOutcome, ObserverId, CancelEffect, ItemsException>,
        app: ItemsApp,
        binding: ItemsAppBinding,
        input: Map<String, JsonValue>,
    ): StepResult {
        return when (normalize(input["kind"]?.asStr().orEmpty())) {
            "event" -> {
                val event = parseEvent(input["event"])
                try {
                    val outcome = store.dispatch(event)
                    StepResult(
                        state = toJson(outcome.snapshot.state),
                        effects = outcome.effects.map(::toJson),
                        ignored = outcome.ignored,
                        queued = outcome.queued,
                        cancelled = outcome.cancelledEffects.map(::toJson),
                        error = null,
                    )
                } catch (t: Throwable) {
                    StepResult(
                        state = toJson(store.currentState),
                        effects = emptyList(),
                        ignored = false,
                        queued = null,
                        cancelled = emptyList(),
                        error = toErrorJson(mapThrowable(binding, t)),
                    )
                }
            }
            "effectresult" -> {
                val effectId = parseEffectId(input["effect_id"])
                val event = parseEvent(input["event"])
                try {
                    val outcome = app.submitEffectResult(effectId, event)
                    store.refreshSnapshot()
                    StepResult(
                        state = toJson(outcome.snapshot.state),
                        effects = outcome.effects.map(::toJson),
                        ignored = outcome.ignored,
                        queued = outcome.queued,
                        cancelled = outcome.cancelledEffects.map(::toJson),
                        error = null,
                    )
                } catch (t: Throwable) {
                    StepResult(
                        state = toJson(store.currentState),
                        effects = emptyList(),
                        ignored = false,
                        queued = null,
                        cancelled = emptyList(),
                        error = toErrorJson(ClientCoreError.map(t, ItemsException::class)),
                    )
                }
            }
            "apiresponse" -> {
                val effectId = parseEffectId(input["effect_id"])
                val response = parseApiResponse(input["response"])
                try {
                    val outcome = app.submitApiResponse(effectId, response)
                    store.refreshSnapshot()
                    StepResult(
                        state = toJson(outcome.snapshot.state),
                        effects = outcome.effects.map(::toJson),
                        ignored = outcome.ignored,
                        queued = outcome.queued,
                        cancelled = outcome.cancelledEffects.map(::toJson),
                        error = null,
                    )
                } catch (t: Throwable) {
                    StepResult(
                        state = toJson(store.currentState),
                        effects = emptyList(),
                        ignored = false,
                        queued = null,
                        cancelled = emptyList(),
                        error = toErrorJson(ClientCoreError.map(t, ItemsException::class)),
                    )
                }
            }
            "closescreen" -> {
                val cancelled = store.closeStore()
                StepResult(
                    state = toJson(store.currentState),
                    effects = emptyList(),
                    ignored = false,
                    queued = null,
                    cancelled = cancelled.map(::toJson),
                    error = null,
                    closed = true,
                )
            }
            else -> error("Unknown input kind: ${input["kind"]}")
        }
    }

    private fun compareExpected(
        fixtureName: String,
        index: Int,
        label: String,
        expected: Map<String, JsonValue>,
        actual: StepResult,
    ) {
        val diffs = mutableListOf<String>()
        fun diff(field: String, expectedValue: JsonValue?, actualValue: JsonValue?) {
            if (expectedValue != actualValue) {
                diffs += "$field: expected $expectedValue but was $actualValue"
            }
        }
        expected["state"]?.let { diff("state", it, actual.state) }
        expected["effects"]?.let { diff("effects", it, JsonValue.Arr(actual.effects)) }
        expected["navigation"]?.let { diff("navigation", it, actual.navigationJson) }
        expected["ignored"]?.let {
            if (it.asBool() != actual.ignored) diffs += "ignored: expected ${it.asBool()} but was ${actual.ignored}"
        }
        expected["cancelled_effects"]?.let { diff("cancelled_effects", it, JsonValue.Arr(actual.cancelled)) }
        expected["queued"]?.let {
            if (actual.queued == null || it.asBool() != actual.queued) {
                diffs += "queued: expected ${it.asBool()} but was ${actual.queued}"
            }
        }
        val expectedError = expected["error"]
        if (expectedError != null && actual.error == null) {
            diffs += "error: expected $expectedError but call succeeded"
        }
        if (expectedError == null && actual.error != null) {
            diffs += "error: expected no error but was ${actual.error}"
        }
        if (expectedError != null && actual.error != null) {
            diff("error", expectedError, actual.error)
        }
        if (diffs.isNotEmpty()) {
            throw AssertionError(
                "Fixture '$fixtureName' step $index ('$label') differs:\n" + diffs.joinToString("\n"),
            )
        }
    }

    private fun mapThrowable(
        binding: ItemsAppBinding,
        t: Throwable,
    ): ClientCoreError<ItemsException> = when (t) {
        is ClientCoreException -> {
            @Suppress("UNCHECKED_CAST")
            t.clientCoreError as ClientCoreError<ItemsException>
        }
        else -> binding.mapError(t)
    }

    private fun parseConfig(configJson: JsonValue?): SampleConfig {
        if (configJson == null) return SampleConfig("https://example.test", "test", 10u)
        return SampleConfig(
            configJson.getString("api_base_url") ?: configJson.getString("apiBaseUrl") ?: "https://example.test",
            configJson.getString("environment") ?: "test",
            (configJson.getNumber("max_items") ?: configJson.getNumber("maxItems") ?: 10.0).toLong().toUInt(),
        )
    }

    private fun parseTabId(value: JsonValue?): TabId {
        val raw = when (value) {
            is JsonValue.Obj -> value.map["value"]?.asStr().orEmpty()
            is JsonValue.Str -> value.value
            else -> ""
        }
        return TabId(raw)
    }

    private fun parseEffectId(value: JsonValue?): EffectId {
        val raw = when (value) {
            is JsonValue.Obj -> value.map["value"]?.asStr().orEmpty()
            is JsonValue.Str -> value.value
            else -> ""
        }
        return EffectId(raw)
    }

    private fun parseEvent(obj: JsonValue?): ItemsEvent = when (normalize(obj?.get("kind")?.asStr().orEmpty())) {
        "loadlist" -> ItemsEvent.LoadList
        "listloaded" -> ItemsEvent.ListLoaded(obj?.get("items")?.asArr().orEmpty().map { parseItemSummary(it) })
        "listloadfailed" -> ItemsEvent.ListLoadFailed(obj?.getString("message").orEmpty())
        "openitem" -> ItemsEvent.OpenItem(obj?.getString("item_id").orEmpty())
        "loaddetail" -> ItemsEvent.LoadDetail(obj?.getString("item_id").orEmpty())
        "detailloaded" -> ItemsEvent.DetailLoaded(parseItemDetail(obj?.get("item")))
        "detailloadfailed" -> ItemsEvent.DetailLoadFailed(obj?.getString("item_id").orEmpty(), obj?.getString("message").orEmpty())
        "navigate" -> ItemsEvent.Navigate(parseNavigationAction(obj?.get("action")))
        "back" -> ItemsEvent.Back
        "opendeeplink" -> ItemsEvent.OpenDeepLink(obj?.getString("url").orEmpty())
        "selecttab" -> ItemsEvent.SelectTab(parseTabId(obj?.get("tab_id")))
        "closetab" -> ItemsEvent.CloseTab(parseTabId(obj?.get("tab_id")))
        "closeothertabs" -> ItemsEvent.CloseOtherTabs(parseTabId(obj?.get("tab_id")))
        "reordertab" -> ItemsEvent.ReorderTab(
            parseTabId(obj?.get("tab_id")),
            (obj?.getNumber("to_index") ?: 0.0).toLong().toUInt(),
        )
        "selectnexttab" -> ItemsEvent.SelectNextTab
        "selectprevioustab" -> ItemsEvent.SelectPreviousTab
        "restoretabs" -> ItemsEvent.RestoreTabs(obj?.getString("json").orEmpty())
        else -> error("Unknown event kind: ${obj?.get("kind")}")
    }

    private fun parseItemSummary(obj: JsonValue?): ItemSummary =
        ItemSummary(obj?.getString("id").orEmpty(), obj?.getString("title").orEmpty(), obj?.getString("subtitle").orEmpty())

    private fun parseItemDetail(obj: JsonValue?): ItemDetail =
        ItemDetail(
            obj?.getString("id").orEmpty(),
            obj?.getString("title").orEmpty(),
            obj?.getString("subtitle").orEmpty(),
            obj?.getString("body").orEmpty(),
        )

    private fun parseNavigationAction(obj: JsonValue?): ItemsNavigationAction =
        when (normalize(obj?.get("kind")?.asStr().orEmpty())) {
            "push" -> ItemsNavigationAction.Push(parseRoute(obj?.get("route")))
            "pop" -> ItemsNavigationAction.Pop
            "back" -> ItemsNavigationAction.Back
            "pop toroot", "poptoroot" -> ItemsNavigationAction.PopToRoot
            "presentmodal" -> ItemsNavigationAction.PresentModal(
                parseRoute(obj?.get("route")),
                parsePresentation(obj?.get("presentation")?.asStr()),
            )
            "dismissmodal" -> ItemsNavigationAction.DismissModal
            "reset" -> ItemsNavigationAction.Reset(parseRoute(obj?.get("root")))
            else -> error("Unknown navigation action: ${obj?.get("kind")}")
        }

    private fun parseRoute(obj: JsonValue?): ItemsRoute = when (normalize(obj?.get("kind")?.asStr().orEmpty())) {
        "list" -> ItemsRoute.List
        "detail" -> ItemsRoute.Detail(obj?.getString("item_id").orEmpty())
        else -> error("Unknown route: ${obj?.get("kind")}")
    }

    private fun parsePresentation(value: String?): ModalPresentation = when (normalize(value.orEmpty())) {
        "sheet" -> ModalPresentation.SHEET
        "fullscreen" -> ModalPresentation.FULL_SCREEN
        else -> error("Unknown presentation: $value")
    }

    private fun parseApiResponse(obj: JsonValue?): ApiResponse = ApiResponse(
        parseEffectId(obj?.get("effect_id")),
        (obj?.getNumber("status") ?: 0.0).toLong().toUShort(),
        obj?.get("headers")?.asArr().orEmpty().map { parseHeader(it) },
        parseBody(obj?.get("body")),
    )

    private fun parseHeader(obj: JsonValue?): Header =
        Header(obj?.getString("name").orEmpty(), obj?.getString("value").orEmpty())

    private fun parseBody(value: JsonValue?): ByteArray = when (value) {
        is JsonValue.Str -> value.value.toByteArray(Charsets.UTF_8)
        is JsonValue.Arr -> value.items.map { it.asNum()?.toInt()?.toByte() ?: 0.toByte() }.toByteArray()
        is JsonValue.Obj -> value.map["base64"]?.asStr()?.let { java.util.Base64.getDecoder().decode(it) } ?: ByteArray(0)
        else -> ByteArray(0)
    }

    // ---- JSON -> Kotlin value conversion (snake_case, tagged enums) ----

    private fun toJson(state: ItemsState): JsonValue = obj(
        "list" to toJson(state.list),
        "detail" to toJson(state.detail),
        "active_list_effect_id" to state.activeListEffectId?.let(::toJson),
        "active_detail_effect_id" to state.activeDetailEffectId?.let(::toJson),
        "navigation" to toJson(state.navigation),
        "tabs" to toJson(state.tabs),
    )

    private fun toJson(workspace: ItemsTabWorkspace): JsonValue = obj(
        "tabs" to JsonValue.Arr(workspace.tabs.map(::toJson)),
        "active_tab" to workspace.activeTab?.let(::toJson),
    )

    private fun toJson(tab: ItemsDocumentTab): JsonValue = obj(
        "id" to toJson(tab.id),
        "title" to str(tab.title),
        "pinned" to JsonValue.Bool(tab.pinned),
        "navigation" to toJson(tab.navigation),
        "outstanding_effects" to JsonValue.Arr(tab.outstandingEffects.map(::toJson)),
        "detail" to toJson(tab.detail),
    )

    private fun toJson(status: ItemsListStatus): JsonValue = when (status) {
        ItemsListStatus.Idle -> obj("kind" to str("idle"))
        ItemsListStatus.Loading -> obj("kind" to str("loading"))
        ItemsListStatus.Empty -> obj("kind" to str("empty"))
        is ItemsListStatus.Loaded -> obj("kind" to str("loaded"), "items" to JsonValue.Arr(status.items.map(::toJson)))
        is ItemsListStatus.Error -> obj("kind" to str("error"), "message" to str(status.message))
    }

    private fun toJson(status: ItemDetailStatus): JsonValue = when (status) {
        ItemDetailStatus.Idle -> obj("kind" to str("idle"))
        is ItemDetailStatus.Loading -> obj("kind" to str("loading"), "item_id" to str(status.itemId))
        is ItemDetailStatus.Loaded -> obj("kind" to str("loaded"), "item" to toJson(status.item))
        is ItemDetailStatus.Error -> obj("kind" to str("error"), "item_id" to str(status.itemId), "message" to str(status.message))
    }

    private fun toJson(item: ItemSummary): JsonValue =
        obj("id" to str(item.id), "title" to str(item.title), "subtitle" to str(item.subtitle))

    private fun toJson(item: ItemDetail): JsonValue =
        obj("id" to str(item.id), "title" to str(item.title), "subtitle" to str(item.subtitle), "body" to str(item.body))

    private fun toJson(nav: ItemsNavigationState): JsonValue = obj(
        "active_tab" to nav.activeTab?.let(::toJson),
        "active_stack" to JsonValue.Arr(nav.activeStack.map(::toJson)),
        "modals" to JsonValue.Arr(nav.modals.map(::toJson)),
        "current_route" to toJson(nav.currentRoute),
        "serialized_current" to toJson(nav.serializedCurrent),
    )

    private fun toJson(modal: ItemsModalEntry): JsonValue = obj(
        "stack" to JsonValue.Arr(modal.stack.map(::toJson)),
        "presentation" to str(when (modal.presentation) {
            ModalPresentation.SHEET -> "sheet"
            ModalPresentation.FULL_SCREEN -> "full_screen"
        }),
    )

    private fun toJson(route: ItemsRoute): JsonValue = when (route) {
        ItemsRoute.List -> obj("kind" to str("list"))
        is ItemsRoute.Detail -> obj("kind" to str("detail"), "item_id" to str(route.itemId))
    }

    private fun toJson(route: SerializedRoute): JsonValue = obj(
        "path" to str(route.path),
        "params" to JsonValue.Arr(route.params.map { obj("key" to str(it.key), "value" to str(it.value)) }),
    )

    private fun toJson(effect: ItemsEffect): JsonValue = when (effect) {
        is ItemsEffect.FetchList -> obj(
            "kind" to str("fetch_list"),
            "effect_id" to toJson(effect.effectId),
            "request" to toJson(effect.request),
        )
        is ItemsEffect.FetchDetail -> obj(
            "kind" to str("fetch_detail"),
            "effect_id" to toJson(effect.effectId),
            "item_id" to str(effect.itemId),
            "request" to toJson(effect.request),
        )
    }

    private fun toJson(request: ApiRequest): JsonValue = obj(
        "effect_id" to toJson(request.effectId),
        "method" to obj("kind" to str(request.method.name.lowercase())),
        "path" to str(request.path),
        "headers" to JsonValue.Arr(request.headers.map { obj("name" to str(it.name), "value" to str(it.value)) }),
        "body" to request.body?.let { JsonValue.Arr(it.toList().map { byte -> JsonValue.Num(byte.toInt().toLong()) }) },
    )

    private fun toJson(effectId: EffectId): JsonValue = obj("value" to str(effectId.value))
    private fun toJson(tabId: TabId): JsonValue = obj("value" to str(tabId.value))
    private fun toJson(cancelled: CancelEffect): JsonValue = obj("effect_id" to toJson(cancelled.effectId))

    private fun toErrorJson(error: ClientCoreError<ItemsException>): JsonValue = when (error) {
        is ClientCoreError.Domain -> obj("kind" to str("reducer"), "error" to toJson(error.error))
        is ClientCoreError.Unmapped -> obj("kind" to str("reducer"), "error" to obj("kind" to str("unmapped"), "detail" to str(error.detail)))
    }

    private fun toJson(error: ItemsException): JsonValue = when (error) {
        is ItemsException.EmptyItemId -> obj("kind" to str("empty_item_id"))
        is ItemsException.InvalidConfig -> obj("kind" to str("invalid_config"), "detail" to str(error.detail))
        is ItemsException.Core -> obj("kind" to str("core"), "source" to toJson(error.source))
        is ItemsException.Router -> obj("kind" to str("router"), "source" to toJson(error.source))
        is ItemsException.DeepLink -> obj("kind" to str("deep_link"), "source" to toJson(error.source))
    }

    private fun toJson(error: CoreException): JsonValue = when (error) {
        is CoreException.EmptyEffectId -> obj("kind" to str("empty_effect_id"))
        is CoreException.DuplicateEffectId -> obj("kind" to str("duplicate_effect_id"), "effect_id" to str(error.effectId))
        is CoreException.InvalidApiRequest -> obj("kind" to str("invalid_api_request"), "detail" to str(error.detail))
        is CoreException.ResponseParseFailed -> obj("kind" to str("response_parse_failed"), "detail" to str(error.detail))
        is CoreException.ScreenClosed -> obj("kind" to str("screen_closed"))
    }

    private fun toJson(error: RouterException): JsonValue = when (error) {
        is RouterException.EmptyStack -> obj("kind" to str("empty_stack"))
        is RouterException.EmptyTabId -> obj("kind" to str("empty_tab_id"))
        is RouterException.DuplicateTabId -> obj("kind" to str("duplicate_tab_id"), "tab_id" to str(error.tabId))
        is RouterException.EmptyTabs -> obj("kind" to str("empty_tabs"))
        is RouterException.TabsNotConfigured -> obj("kind" to str("tabs_not_configured"))
        is RouterException.UnknownTab -> obj("kind" to str("unknown_tab"), "tab_id" to str(error.tabId))
        is RouterException.CannotPopRoot -> obj("kind" to str("cannot_pop_root"))
        is RouterException.InvalidDepth -> obj("kind" to str("invalid_depth"), "depth" to JsonValue.Num(error.depth.toLong()), "current_depth" to JsonValue.Num(error.currentDepth.toLong()))
        is RouterException.NoModalToDismiss -> obj("kind" to str("no_modal_to_dismiss"))
        is RouterException.InvalidRoutePath -> obj("kind" to str("invalid_route_path"), "path" to str(error.path))
        is RouterException.EmptyRouteParamKey -> obj("kind" to str("empty_route_param_key"))
        is RouterException.RouteDeserializationFailed -> obj("kind" to str("route_deserialization_failed"), "detail" to str(error.detail))
        is RouterException.UnknownRoute -> obj("kind" to str("unknown_route"), "path" to str(error.path))
        is RouterException.CannotClosePinnedTab -> obj("kind" to str("cannot_close_pinned_tab"))
        is RouterException.CannotReorderPinnedTab -> obj("kind" to str("cannot_reorder_pinned_tab"))
        is RouterException.DuplicateEffectId -> obj("kind" to str("duplicate_effect_id"), "effect_id" to str(error.effectId))
        is RouterException.EmptyEffectId -> obj("kind" to str("empty_effect_id"))
        is RouterException.InvalidTabIndex -> obj("kind" to str("invalid_tab_index"), "index" to JsonValue.Num(error.index.toLong()), "tab_count" to JsonValue.Num(error.tabCount.toLong()))
        is RouterException.NoActiveTab -> obj("kind" to str("no_active_tab"))
        is RouterException.TabWorkspaceJson -> obj("kind" to str("tab_workspace_json"), "message" to str(error.detail))
    }

    private fun toJson(error: DeepLinkException): JsonValue = when (error) {
        is DeepLinkException.Malformed -> obj("kind" to str("malformed"), "link" to str(error.link), "detail" to str(error.detail))
        is DeepLinkException.Unknown -> obj("kind" to str("unknown"), "path" to str(error.path))
    }

    private fun checkEqual(fixtureName: String, index: Int, field: String, expected: JsonValue, actual: JsonValue) {
        if (expected != actual) {
            throw AssertionError("Fixture '$fixtureName' step $index ($field) differs:\nexpected: $expected\nactual:   $actual")
        }
    }

    private fun locateFixturesDir(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, "fixtures/items")
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        error("fixtures/items not found from ${System.getProperty("user.dir")}")
    }

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private fun normalize(value: String): String = value.lowercase().replace("_", "").replace("-", "").replace(" ", "")

    private fun str(value: String): JsonValue = JsonValue.Str(value)

    private fun obj(vararg entries: Pair<String, JsonValue?>): JsonValue {
        val map = LinkedHashMap<String, JsonValue>()
        for ((key, value) in entries) map[key] = value ?: JsonValue.Null()
        return JsonValue.Obj(map)
    }

    private data class StepResult(
        val state: JsonValue,
        val effects: List<JsonValue>,
        val ignored: Boolean,
        val queued: Boolean?,
        val cancelled: List<JsonValue>,
        val error: JsonValue?,
        val closed: Boolean = false,
    ) {
        val navigationJson: JsonValue get() = (state as? JsonValue.Obj)?.map?.get("navigation") ?: JsonValue.Null()
    }

    private sealed class JsonValue {
        fun asObj(): Map<String, JsonValue> = (this as? Obj)?.map.orEmpty()
        fun asArr(): List<JsonValue> = (this as? Arr)?.items.orEmpty()
        fun get(key: String): JsonValue? = (this as? Obj)?.map?.get(key)
        fun getString(key: String): String? = get(key)?.asStr()
        fun getNumber(key: String): Double? = get(key)?.asNum()
        fun asStr(): String? = (this as? Str)?.value
        fun asNum(): Double? = (this as? Num)?.value?.toDouble()

        data class Obj(val map: LinkedHashMap<String, JsonValue>) : JsonValue()
        data class Arr(val items: List<JsonValue>) : JsonValue()
        data class Str(val value: String) : JsonValue()
        data class Num(val value: Number) : JsonValue() {
            override fun equals(other: Any?): Boolean =
                other is Num && value.toDouble() == other.value.toDouble()
            override fun hashCode(): Int = value.toDouble().hashCode()
        }
        data class Bool(val value: Boolean) : JsonValue()
        class Null : JsonValue() {
            override fun equals(other: Any?): Boolean = other is Null
            override fun hashCode(): Int = 0
        }
    }

    private fun JsonValue?.asObj(): Map<String, JsonValue> = (this as? JsonValue.Obj)?.map ?: emptyMap()
    private fun JsonValue?.asArr(): List<JsonValue> = (this as? JsonValue.Arr)?.items ?: emptyList()
    private fun JsonValue?.asStr(): String? = (this as? JsonValue.Str)?.value
    private fun JsonValue?.asBool(): Boolean = (this as? JsonValue.Bool)?.value ?: false
    private fun JsonValue?.asNum(): Double? = (this as? JsonValue.Num)?.value?.toDouble()
    private fun JsonValue?.get(key: String): JsonValue? = (this as? JsonValue.Obj)?.map?.get(key)
    private fun JsonValue?.getString(key: String): String? = get(key)?.asStr()
    private fun JsonValue?.getNumber(key: String): Double? = get(key)?.asNum()

    private class JsonParser(private val text: String) {
        private var pos = 0

        fun parseValue(): JsonValue {
            skipWhitespace()
            return when (peek()) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonValue.Str(parseString())
                't' -> { expect("true"); JsonValue.Bool(true) }
                'f' -> { expect("false"); JsonValue.Bool(false) }
                'n' -> { expect("null"); JsonValue.Null() }
                else -> parseNumber()
            }
        }

        private fun parseObject(): JsonValue {
            expectChar('{')
            val map = LinkedHashMap<String, JsonValue>()
            skipWhitespace()
            if (peek() == '}') { pos++; return JsonValue.Obj(map) }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expectChar(':')
                map[key] = parseValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> { pos++; return JsonValue.Obj(map) }
                    else -> error("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(): JsonValue {
            expectChar('[')
            val items = mutableListOf<JsonValue>()
            skipWhitespace()
            if (peek() == ']') { pos++; return JsonValue.Arr(items) }
            while (true) {
                items += parseValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> { pos++; return JsonValue.Arr(items) }
                    else -> error("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            expectChar('"')
            val sb = StringBuilder()
            while (true) {
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> when (val esc = text[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            sb.append(text.substring(pos, pos + 4).toInt(16).toChar())
                            pos += 4
                        }
                        else -> error("Bad escape \\$esc")
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun parseNumber(): JsonValue {
            val start = pos
            while (pos < text.length && text[pos] in "-+0123456789.eE") pos++
            val raw = text.substring(start, pos)
            return JsonValue.Num(if (raw.any { it == '.' || it == 'e' || it == 'E' }) raw.toDouble() else raw.toLong())
        }

        private fun peek(): Char = if (pos < text.length) text[pos] else error("Unexpected end of JSON")
        private fun skipWhitespace() { while (pos < text.length && text[pos].isWhitespace()) pos++ }
        private fun expectChar(c: Char) { skipWhitespace(); if (peek() != c) error("Expected '$c' at $pos"); pos++ }
        private fun expect(word: String) { if (!text.startsWith(word, pos)) error("Expected $word at $pos"); pos += word.length }
    }
}
