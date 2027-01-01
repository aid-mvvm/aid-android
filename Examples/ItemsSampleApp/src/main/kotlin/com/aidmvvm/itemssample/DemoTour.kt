package com.aidmvvm.itemssample

import org.json.JSONArray
import org.json.JSONObject
import uniffi.aid_mvvm_core.ApiResponse
import uniffi.aid_mvvm_core.EffectId
import uniffi.aid_mvvm_core.Header
import uniffi.aid_mvvm_router.ModalPresentation
import uniffi.aid_mvvm_router.TabId
import uniffi.sample_client_core.ItemDetail
import uniffi.sample_client_core.ItemSummary
import uniffi.sample_client_core.ItemsApp
import uniffi.sample_client_core.ItemsDispatchOutcome
import uniffi.sample_client_core.ItemsEffect
import uniffi.sample_client_core.ItemsEvent
import uniffi.sample_client_core.ItemsException
import uniffi.sample_client_core.ItemsNavigationAction
import uniffi.sample_client_core.ItemsRoute
import uniffi.sample_client_core.ItemsState
import uniffi.sample_client_core.SampleConfig

data class DemoTourCheckpoint(
    val id: String,
    val step: Int,
    val caption: String,
)

data class DemoTourScene(
    val id: String,
    val title: String,
    val checkpoints: List<DemoTourCheckpoint>,
    val startStep: Int,
    val endStep: Int,
)

data class DemoTourCheckpointHit(
    val sceneId: String,
    val checkpoint: DemoTourCheckpoint,
) {
    val id: String get() = checkpoint.id
    val step: Int get() = checkpoint.step
    val caption: String get() = checkpoint.caption
}

private data class DemoTourStep(
    val index: Int,
    val label: String,
    val input: JSONObject,
    val expected: JSONObject?,
)

class DemoTour(json: String) {
    val config: SampleConfig
    val scenes: List<DemoTourScene>

    private val steps: List<DemoTourStep>
    private var app: ItemsApp? = null
    private var onRefresh: () -> Unit = {}

    private var _nextIndex: Int = 0
    val nextIndex: Int get() = _nextIndex

    val finished: Boolean get() = _nextIndex >= steps.size

    private val _cancelledEffectIds = linkedSetOf<String>()
    val cancelledEffectIds: Set<String> get() = _cancelledEffectIds.toSet()

    private val completedScenes = linkedSetOf<String>()
    private val completedCheckpoints = linkedSetOf<String>()

    init {
        val root = JSONObject(json)
        val schemaVersion = root.optInt("schema_version", -1)
        require(schemaVersion == 1) { "DemoTour: expected schema_version 1, got $schemaVersion" }
        val tourVersion = root.optInt("tour_version", -1)
        require(tourVersion == 1) { "DemoTour: expected tour_version 1, got $tourVersion" }

        val configJson = root.getJSONObject("config")
        config = SampleConfig(
            apiBaseUrl = configJson.getString("api_base_url"),
            environment = configJson.getString("environment"),
            maxItems = configJson.getLong("max_items").toUInt(),
        )

        val allScenes = mutableListOf<DemoTourScene>()
        val allPlatforms = mutableListOf<List<String>>()
        val scenesJson = root.getJSONArray("scenes")
        for (i in 0 until scenesJson.length()) {
            val sceneJson = scenesJson.getJSONObject(i)
            val platforms = mutableListOf<String>()
            val platformsJson = sceneJson.optJSONArray("platforms")
            if (platformsJson != null) {
                for (j in 0 until platformsJson.length()) platforms.add(platformsJson.getString(j))
            }
            val checkpoints = mutableListOf<DemoTourCheckpoint>()
            val checkpointsJson = sceneJson.optJSONArray("checkpoints")
            if (checkpointsJson != null) {
                for (j in 0 until checkpointsJson.length()) {
                    val cp = checkpointsJson.getJSONObject(j)
                    checkpoints.add(
                        DemoTourCheckpoint(
                            id = cp.getString("id"),
                            step = cp.getInt("step"),
                            caption = cp.getString("caption"),
                        ),
                    )
                }
            }
            allPlatforms.add(platforms)
            allScenes.add(
                DemoTourScene(
                    id = sceneJson.getString("id"),
                    title = sceneJson.getString("title"),
                    checkpoints = checkpoints,
                    startStep = sceneJson.getInt("start_step"),
                    endStep = sceneJson.getInt("end_step"),
                ),
            )
        }

        val applicable = allScenes.filterIndexed { index, _ -> "android" in allPlatforms[index] }
        require(applicable.isNotEmpty()) { "DemoTour: no scenes applicable to android" }
        // Android scenes must be a contiguous prefix starting at step 0.
        require(applicable.first().startStep == 0) {
            "DemoTour: android scenes must start at step 0, got ${applicable.first().startStep}"
        }
        for (i in 1 until applicable.size) {
            require(applicable[i].startStep == applicable[i - 1].endStep) {
                "DemoTour: android scenes must be contiguous: ${applicable[i - 1].id} ends at ${applicable[i - 1].endStep} but ${applicable[i].id} starts at ${applicable[i].startStep}"
            }
        }
        val firstNonAndroid = allScenes.indexOfFirst { it !in applicable }
        if (firstNonAndroid >= 0) {
            require(allScenes.subList(firstNonAndroid, allScenes.size).none { it in applicable }) {
                "DemoTour: android scenes must form a prefix; found android scene after non-android scene"
            }
        }

        val required = listOf(
            "loading", "list-and-detail", "back-navigation", "modal",
            "deep-link", "empty-state", "error-retry", "stale-results",
        )
        val applicableIds = applicable.map { it.id }.toSet()
        for (id in required) {
            require(id in applicableIds) { "DemoTour: required android scene '$id' is missing" }
        }
        for (scene in applicable) {
            require(scene.checkpoints.isNotEmpty()) { "DemoTour: scene '${scene.id}' has no checkpoints" }
        }
        scenes = applicable

        val lastAndroidEnd = applicable.last().endStep
        val parsedSteps = mutableListOf<DemoTourStep>()
        val stepsJson = root.getJSONArray("steps")
        for (i in 0 until stepsJson.length()) {
            if (i >= lastAndroidEnd) break
            val stepJson = stepsJson.getJSONObject(i)
            parsedSteps.add(
                DemoTourStep(
                    index = i,
                    label = stepJson.optString("label", ""),
                    input = stepJson.getJSONObject("input"),
                    expected = stepJson.optJSONObject("expected"),
                ),
            )
        }
        require(parsedSteps.size == lastAndroidEnd) {
            "DemoTour: expected $lastAndroidEnd android steps, got ${parsedSteps.size}"
        }
        steps = parsedSteps
    }

    fun attach(app: ItemsApp, onRefresh: () -> Unit) {
        this.app = app
        this.onRefresh = onRefresh
    }

    fun nextInput(): JSONObject? = if (finished) null else steps[_nextIndex].input

    fun checkpointsForStep(step: Int): List<DemoTourCheckpointHit> =
        scenes.flatMap { scene ->
            scene.checkpoints.filter { it.step == step }.map { DemoTourCheckpointHit(scene.id, it) }
        }

    fun acceptUiEvent(event: ItemsEvent) {
        if (finished) throw AssertionError("DemoTour: no next step to accept UI event $event")
        val step = steps[_nextIndex]
        val input = step.input
        if (input.optString("kind") != "event") {
            throw AssertionError(
                "Step ${step.index} (${step.label}): expected an event input but got '${input.optString("kind")}'",
            )
        }
        val expectedEvent = jsonToEvent(input.getJSONObject("event"))
        if (canonicalEvent(expectedEvent) != canonicalEvent(event)) {
            throw AssertionError(
                "Step ${step.index} (${step.label}): UI event $event does not match expected event $expectedEvent",
            )
        }
        advance()
    }

    fun advance() {
        if (finished) throw AssertionError("DemoTour: advance() called after tour finished")
        val boundApp = app ?: throw IllegalStateException("DemoTour: attach() must be called before advance()")
        val step = steps[_nextIndex]
        val input = step.input
        try {
            val outcome: ItemsDispatchOutcome = when (input.optString("kind")) {
                "event" -> boundApp.dispatch(jsonToEvent(input.getJSONObject("event")))
                "api_response" -> {
                    val responseJson = input.getJSONObject("response")
                    val bodyArray = responseJson.optJSONArray("body")
                    val body = ByteArray(bodyArray?.length() ?: 0) { idx -> bodyArray!!.getInt(idx).toByte() }
                    val headers = mutableListOf<Header>()
                    val headersJson = responseJson.optJSONArray("headers")
                    if (headersJson != null) {
                        for (i in 0 until headersJson.length()) {
                            val h = headersJson.getJSONObject(i)
                            headers.add(Header(h.getString("name"), h.getString("value")))
                        }
                    }
                    val effectId = jsonToEffectId(input.getJSONObject("effect_id"))
                    boundApp.submitApiResponse(
                        effectId,
                        ApiResponse(
                            effectId = jsonToEffectId(responseJson.getJSONObject("effect_id")),
                            status = responseJson.getInt("status").toUShort(),
                            headers = headers,
                            body = body,
                        ),
                    )
                }
                "effect_result" -> boundApp.submitEffectResult(
                    jsonToEffectId(input.getJSONObject("effect_id")),
                    jsonToEvent(input.getJSONObject("event")),
                )
                else -> throw AssertionError("Step ${step.index} (${step.label}): unknown input kind '${input.optString("kind")}'")
            }
            onRefresh()
            assertExpected(step, outcome)
        } catch (e: ItemsException) {
            onRefresh()
            val expectedError = step.expected?.optJSONObject("error")
            if (expectedError == null || expectedError == JSONObject.NULL) {
                throw AssertionError("Step ${step.index} (${step.label}): unexpected exception $e")
            }
            assertErrorMatches(step, e.toString())
        }
        for (hit in checkpointsForStep(step.index)) {
            completedCheckpoints.add("${hit.sceneId}:${hit.id}")
        }
        for (scene in scenes) {
            if (step.index >= scene.startStep && step.index < scene.endStep) {
                // Mark scene complete only when its last step has run.
                if (step.index == scene.endStep - 1) completedScenes.add(scene.id)
            }
        }
        _nextIndex++
    }

    fun assertComplete() {
        if (!finished) {
            throw AssertionError("DemoTour: tour not complete: nextIndex=$_nextIndex of ${steps.size}")
        }
        val missingScenes = scenes.map { it.id }.filter { it !in completedScenes }
        if (missingScenes.isNotEmpty()) {
            throw AssertionError("DemoTour: incomplete scenes: $missingScenes")
        }
        val missingCheckpoints = scenes.flatMap { scene ->
            scene.checkpoints.map { "${scene.id}:${it.id}" }.filter { it !in completedCheckpoints }
        }
        if (missingCheckpoints.isNotEmpty()) {
            throw AssertionError("DemoTour: incomplete checkpoints: $missingCheckpoints")
        }
    }

    private fun fail(step: DemoTourStep, message: String): Nothing =
        throw AssertionError("Step ${step.index} (${step.label}): $message")

    private fun assertExpected(step: DemoTourStep, outcome: ItemsDispatchOutcome) {
        val expected = step.expected ?: return
        if (expected.has("ignored") && expected.get("ignored") != JSONObject.NULL) {
            if (outcome.ignored != expected.getBoolean("ignored")) {
                fail(step, "expected ignored=${expected.getBoolean("ignored")}, got ${outcome.ignored}")
            }
        }
        if (expected.has("queued") && expected.get("queued") != JSONObject.NULL) {
            if (outcome.queued != expected.getBoolean("queued")) {
                fail(step, "expected queued=${expected.getBoolean("queued")}, got ${outcome.queued}")
            }
        }
        if (expected.has("effects") && expected.get("effects") != JSONObject.NULL) {
            val expectedEffects = expected.getJSONArray("effects")
            if (expectedEffects.length() != outcome.effects.size) {
                fail(step, "expected ${expectedEffects.length()} effects, got ${outcome.effects.size}: ${outcome.effects}")
            }
            for (i in 0 until expectedEffects.length()) {
                val exp = expectedEffects.getJSONObject(i)
                val actual = outcome.effects[i]
                val actualKind = when (actual) {
                    is ItemsEffect.FetchList -> "fetch_list"
                    is ItemsEffect.FetchDetail -> "fetch_detail"
                }
                val actualEffectId = when (actual) {
                    is ItemsEffect.FetchList -> actual.effectId.value
                    is ItemsEffect.FetchDetail -> actual.effectId.value
                }
                val actualPath = when (actual) {
                    is ItemsEffect.FetchList -> actual.request.path
                    is ItemsEffect.FetchDetail -> actual.request.path
                }
                val expEffectId = exp.optJSONObject("effect_id")?.optString("value")
                if (expEffectId != null && expEffectId != actualEffectId) {
                    fail(step, "effect $i: expected effect_id $expEffectId, got $actualEffectId")
                }
                if (exp.optString("kind") != actualKind) {
                    fail(step, "effect $i: expected kind ${exp.optString("kind")}, got $actualKind")
                }
                val expPath = exp.optJSONObject("request")?.optString("path")
                if (expPath != null && expPath != actualPath) {
                    fail(step, "effect $i: expected request path $expPath, got $actualPath")
                }
            }
        }
        if (expected.has("cancelled_effects") && expected.get("cancelled_effects") != JSONObject.NULL) {
            val expectedCancelled = mutableSetOf<String>()
            val arr = expected.getJSONArray("cancelled_effects")
            for (i in 0 until arr.length()) {
                expectedCancelled.add(arr.getJSONObject(i).getJSONObject("effect_id").getString("value"))
            }
            val actualCancelled = outcome.cancelledEffects.map { it.effectId.value }.toSet()
            if (expectedCancelled != actualCancelled) {
                fail(step, "expected cancelled_effects $expectedCancelled, got $actualCancelled")
            }
            _cancelledEffectIds.addAll(actualCancelled)
        }
        val errorJson = expected.optJSONObject("error")
        if (errorJson != null && errorJson != JSONObject.NULL) {
            val rendered = outcome.laterErrors.joinToString { it.toString() }
            if (outcome.laterErrors.isEmpty() || !rendered.contains("cannot_pop_root", ignoreCase = true) &&
                !rendered.contains("CannotPopRoot")
            ) {
                // Some dispatches surface the error only via the thrown exception,
                // handled in advance(); a returned outcome with no matching error is a mismatch.
                if (outcome.laterErrors.isEmpty()) {
                    fail(step, "expected error $errorJson but dispatch returned no laterErrors")
                } else {
                    fail(step, "expected error $errorJson, got laterErrors $rendered")
                }
            }
        } else if (outcome.laterErrors.isNotEmpty()) {
            fail(step, "unexpected laterErrors ${outcome.laterErrors}")
        }

        val boundApp = app ?: return
        val state: ItemsState = try {
            boundApp.snapshot().state
        } catch (e: ItemsException) {
            return
        }
        val navigationJson = expected.optJSONObject("navigation")
            ?: expected.optJSONObject("state")?.optJSONObject("navigation")
        if (navigationJson != null) assertNavigation(step, navigationJson, state)
        val stateJson = expected.optJSONObject("state")
        if (stateJson != null) {
            stateJson.optJSONObject("list")?.let { assertList(step, it, state) }
            stateJson.optJSONObject("detail")?.let { assertDetail(step, it, state) }
            stateJson.optJSONObject("active_list_effect_id")?.let {
                val actual = state.activeListEffectId?.value
                if (it.optString("value") != actual) fail(step, "active_list_effect_id: expected ${it.optString("value")}, got $actual")
            }
            stateJson.optJSONObject("active_detail_effect_id")?.let {
                val actual = state.activeDetailEffectId?.value
                if (it.optString("value") != actual) fail(step, "active_detail_effect_id: expected ${it.optString("value")}, got $actual")
            }
        }
    }

    private fun assertErrorMatches(step: DemoTourStep, rendered: String) {
        if (!rendered.contains("cannot_pop_root", ignoreCase = true) && !rendered.contains("CannotPopRoot")) {
            fail(step, "expected cannot_pop_root error, got $rendered")
        }
    }

    private fun assertNavigation(step: DemoTourStep, json: JSONObject, state: ItemsState) {
        val nav = state.navigation
        json.optJSONObject("current_route")?.let { expectedRoute ->
            val actual = routeToJson(nav.currentRoute)
            if (actual.optString("kind") != expectedRoute.optString("kind")) {
                fail(step, "current_route: expected ${expectedRoute.optString("kind")}, got ${actual.optString("kind")}")
            }
            if (expectedRoute.has("item_id") && expectedRoute.optString("item_id") != actual.optString("item_id")) {
                fail(step, "current_route item_id: expected ${expectedRoute.optString("item_id")}, got ${actual.optString("item_id")}")
            }
        }
        json.optJSONArray("active_stack")?.let { arr ->
            if (arr.length() != nav.activeStack.size) {
                fail(step, "active_stack: expected size ${arr.length()}, got ${nav.activeStack.size}")
            }
            for (i in 0 until arr.length()) {
                val exp = arr.getJSONObject(i)
                val actual = routeToJson(nav.activeStack[i])
                if (exp.optString("kind") != actual.optString("kind") ||
                    (exp.has("item_id") && exp.optString("item_id") != actual.optString("item_id"))
                ) {
                    fail(step, "active_stack[$i]: expected $exp, got $actual")
                }
            }
        }
        if (json.has("modals")) {
            val modalsValue = json.get("modals")
            val expectedCount = when (modalsValue) {
                is Number -> modalsValue.toInt()
                is JSONArray -> modalsValue.length()
                else -> null
            }
            if (expectedCount != null && expectedCount != nav.modals.size) {
                fail(step, "modals: expected count $expectedCount, got ${nav.modals.size}")
            }
        }
        if (json.has("active_tab")) {
            val tabValue = json.get("active_tab")
            val expectedTab = if (tabValue == JSONObject.NULL) null else tabValue.toString().trim('"')
            val actualTab = nav.activeTab?.value
            if (expectedTab != actualTab) {
                fail(step, "active_tab: expected $expectedTab, got $actualTab")
            }
        }
    }

    private fun assertList(step: DemoTourStep, json: JSONObject, state: ItemsState) {
        val kind = json.optString("kind")
        val actual = state.list
        val actualKind = when (actual) {
            is uniffi.sample_client_core.ItemsListStatus.Idle -> "idle"
            is uniffi.sample_client_core.ItemsListStatus.Loading -> "loading"
            is uniffi.sample_client_core.ItemsListStatus.Empty -> "empty"
            is uniffi.sample_client_core.ItemsListStatus.Loaded -> "loaded"
            is uniffi.sample_client_core.ItemsListStatus.Error -> "error"
        }
        if (kind.isNotEmpty() && kind != actualKind) fail(step, "list: expected $kind, got $actualKind")
        if (actual is uniffi.sample_client_core.ItemsListStatus.Loaded && json.has("items")) {
            val items = json.getJSONArray("items")
            if (items.length() != actual.items.size) fail(step, "list items: expected ${items.length()}, got ${actual.items.size}")
            for (i in 0 until items.length()) {
                val exp = items.getJSONObject(i)
                val act = actual.items[i]
                if (exp.optString("id") != act.id || exp.optString("title") != act.title ||
                    (exp.has("subtitle") && exp.optString("subtitle") != act.subtitle)
                ) {
                    fail(step, "list items[$i]: expected $exp, got id=${act.id} title=${act.title} subtitle=${act.subtitle}")
                }
            }
        }
        if (actual is uniffi.sample_client_core.ItemsListStatus.Error && json.has("message") &&
            json.optString("message") != actual.message
        ) {
            fail(step, "list error message: expected ${json.optString("message")}, got ${actual.message}")
        }
    }

    private fun assertDetail(step: DemoTourStep, json: JSONObject, state: ItemsState) {
        val kind = json.optString("kind")
        val actual = state.detail
        val actualKind = when (actual) {
            is uniffi.sample_client_core.ItemDetailStatus.Idle -> "idle"
            is uniffi.sample_client_core.ItemDetailStatus.Loading -> "loading"
            is uniffi.sample_client_core.ItemDetailStatus.Loaded -> "loaded"
            is uniffi.sample_client_core.ItemDetailStatus.Error -> "error"
        }
        if (kind.isNotEmpty() && kind != actualKind) fail(step, "detail: expected $kind, got $actualKind")
        if (actual is uniffi.sample_client_core.ItemDetailStatus.Loaded && json.has("item")) {
            val exp = json.getJSONObject("item")
            val act = actual.item
            if (exp.optString("id") != act.id || exp.optString("title") != act.title ||
                (exp.has("subtitle") && exp.optString("subtitle") != act.subtitle) ||
                (exp.has("body") && exp.optString("body") != act.body)
            ) {
                fail(step, "detail item: expected $exp, got id=${act.id} title=${act.title}")
            }
        }
        if (actual is uniffi.sample_client_core.ItemDetailStatus.Error && json.has("message") &&
            json.optString("message") != actual.message
        ) {
            fail(step, "detail error message: expected ${json.optString("message")}, got ${actual.message}")
        }
    }

    companion object {
        fun normalizeDeepLink(url: String): String = when {
            url == "aid://items" || url == "aid://items/" -> "https://example.com/items"
            url.startsWith("aid://items") -> "https://example.com/items" + url.removePrefix("aid://items")
            else -> url
        }

        fun jsonToEffectId(json: JSONObject): EffectId = EffectId(json.getString("value"))

        fun jsonToEvent(json: JSONObject): ItemsEvent = when (json.getString("kind")) {
            "load_list" -> ItemsEvent.LoadList
            "open_item" -> ItemsEvent.OpenItem(json.getString("item_id"))
            "load_detail" -> ItemsEvent.LoadDetail(json.getString("item_id"))
            "list_load_failed" -> ItemsEvent.ListLoadFailed(json.getString("message"))
            "detail_load_failed" -> ItemsEvent.DetailLoadFailed(json.getString("item_id"), json.getString("message"))
            "select_tab" -> ItemsEvent.SelectTab(TabId(json.getJSONObject("tab_id").getString("value")))
            "close_tab" -> ItemsEvent.CloseTab(TabId(json.getJSONObject("tab_id").getString("value")))
            "back" -> ItemsEvent.Back
            "open_deep_link" -> ItemsEvent.OpenDeepLink(json.getString("url"))
            "navigate" -> ItemsEvent.Navigate(jsonToNavigationAction(json.getJSONObject("action")))
            else -> throw IllegalArgumentException("DemoTour: unknown event kind '${json.getString("kind")}'")
        }

        fun jsonToNavigationAction(json: JSONObject): ItemsNavigationAction = when (json.getString("kind")) {
            "push" -> ItemsNavigationAction.Push(jsonToRoute(json.getJSONObject("route")))
            "pop" -> ItemsNavigationAction.Pop
            "back" -> ItemsNavigationAction.Back
            "pop_to_root" -> ItemsNavigationAction.PopToRoot
            "present_modal" -> ItemsNavigationAction.PresentModal(
                jsonToRoute(json.getJSONObject("route")),
                ModalPresentation.valueOf(json.getJSONObject("presentation").getString("kind").uppercase()),
            )
            "dismiss_modal" -> ItemsNavigationAction.DismissModal
            "reset" -> ItemsNavigationAction.Reset(jsonToRoute(json.getJSONObject("root")))
            else -> throw IllegalArgumentException("DemoTour: unknown navigation action '${json.getString("kind")}'")
        }

        fun jsonToRoute(json: JSONObject): ItemsRoute = when (json.getString("kind")) {
            "list" -> ItemsRoute.List
            "detail" -> ItemsRoute.Detail(json.getString("item_id"))
            else -> throw IllegalArgumentException("DemoTour: unknown route kind '${json.getString("kind")}'")
        }

        fun routeToJson(route: ItemsRoute): JSONObject = when (route) {
            is ItemsRoute.List -> JSONObject().put("kind", "list")
            is ItemsRoute.Detail -> JSONObject().put("kind", "detail").put("item_id", route.itemId)
        }

        fun canonicalEvent(event: ItemsEvent): String = when (event) {
            is ItemsEvent.LoadList -> "load_list"
            is ItemsEvent.ListLoaded -> "list_loaded:${event.items.joinToString(",") { it.id }}"
            is ItemsEvent.ListLoadFailed -> "list_load_failed:${event.message}"
            is ItemsEvent.OpenItem -> "open_item:${event.itemId}"
            is ItemsEvent.LoadDetail -> "load_detail:${event.itemId}"
            is ItemsEvent.DetailLoaded -> "detail_loaded:${event.item.id}"
            is ItemsEvent.DetailLoadFailed -> "detail_load_failed:${event.itemId}:${event.message}"
            is ItemsEvent.Navigate -> "navigate:${canonicalAction(event.action)}"
            is ItemsEvent.Back -> "back"
            is ItemsEvent.OpenDeepLink -> "open_deep_link:${normalizeDeepLink(event.url)}"
            is ItemsEvent.SelectTab -> "select_tab:${event.tabId.value}"
            is ItemsEvent.CloseTab -> "close_tab:${event.tabId.value}"
            is ItemsEvent.CloseOtherTabs -> "close_other_tabs:${event.tabId.value}"
            is ItemsEvent.ReorderTab -> "reorder_tab:${event.tabId.value}:${event.toIndex}"
            is ItemsEvent.SelectNextTab -> "select_next_tab"
            is ItemsEvent.SelectPreviousTab -> "select_previous_tab"
            is ItemsEvent.RestoreTabs -> "restore_tabs:${event.json}"
        }

        private fun canonicalAction(action: ItemsNavigationAction): String = when (action) {
            is ItemsNavigationAction.Push -> "push:${routeToJson(action.route)}"
            is ItemsNavigationAction.Pop -> "pop"
            is ItemsNavigationAction.Back -> "back"
            is ItemsNavigationAction.PopToRoot -> "pop_to_root"
            is ItemsNavigationAction.PresentModal -> "present_modal:${routeToJson(action.route)}:${action.presentation}"
            is ItemsNavigationAction.DismissModal -> "dismiss_modal"
            is ItemsNavigationAction.Reset -> "reset:${routeToJson(action.root)}"
        }
    }
}
