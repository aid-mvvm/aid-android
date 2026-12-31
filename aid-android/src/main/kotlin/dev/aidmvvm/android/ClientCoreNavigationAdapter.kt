package dev.aidmvvm.android

class ClientCoreNavigationAdapter<
    Snapshot : ClientCoreSnapshot<State, Revision>,
    State,
    Revision : Comparable<Revision>,
    Event,
    DispatchOutcome,
    ObserverToken,
    CancelEffect,
    Failure : Throwable,
    Route,
    Modal : ClientCoreModal<Route>,
    Tab,
    Navigation : ClientCoreNavigationState<Route, Modal, Tab>,
>(
    private val store: ClientCoreStore<
        Snapshot, State, Revision, Event, DispatchOutcome, ObserverToken, CancelEffect, Failure>,
    private val navigation: (State) -> Navigation,
    private val backEvent: Event,
    private val dismissModalEvent: Event,
    private val selectTabEvent: ((Tab) -> Event)? = null,
) {

    val navigationState: Navigation
        get() = navigation(store.currentState)

    val rootRoute: Route?
        get() = NavigationStackDiff.root(navigationState.activeStack)

    val path: List<Route>
        get() = NavigationStackDiff.path(navigationState.activeStack)

    val modals: List<Modal>
        get() = navigationState.modals

    val activeTab: Tab?
        get() = navigationState.activeTab

    val canGoBack: Boolean
        get() = modals.isNotEmpty() || navigationState.activeStack.size > 1

    fun onSystemBack(): Boolean {
        if (!canGoBack) {
            return false
        }
        return dispatch(backEvent)
    }

    fun applyPathChange(updatedPath: List<Route>): Int {
        val count = NavigationStackDiff.popCount(path, updatedPath) ?: return 0
        return dispatchBackCount(count)
    }

    fun modalRoot(index: Int): Route? {
        val modal = modals.getOrNull(index) ?: return null
        return NavigationStackDiff.root(modal.stack)
    }

    fun modalPath(index: Int): List<Route> {
        val modal = modals.getOrNull(index) ?: return emptyList()
        return NavigationStackDiff.path(modal.stack)
    }

    fun modalPresentation(index: Int): ClientCoreModalPresentation? {
        return modals.getOrNull(index)?.modalPresentation
    }

    fun isModalPresented(index: Int): Boolean {
        return index in modals.indices
    }

    fun applyModalPathChange(index: Int, updatedPath: List<Route>): Int {
        if (index != modals.lastIndex) {
            return 0
        }
        val count = NavigationStackDiff.popCount(modalPath(index), updatedPath) ?: return 0
        return dispatchBackCount(count)
    }

    fun applyModalPresentationChange(index: Int, isPresented: Boolean): Boolean {
        if (isPresented) {
            return false
        }
        if (index != modals.lastIndex) {
            return false
        }
        if (!isModalPresented(index)) {
            return false
        }
        return dispatch(dismissModalEvent)
    }

    fun selectTab(tab: Tab): Boolean {
        val eventFactory = selectTabEvent ?: return false
        if (tab == activeTab) {
            return false
        }
        return dispatch(eventFactory(tab))
    }

    private fun dispatchBackCount(count: Int): Int {
        var dispatched = 0
        while (dispatched < count) {
            if (!dispatch(backEvent)) {
                return 0
            }
            dispatched++
        }
        return dispatched
    }

    private fun dispatch(event: Event): Boolean {
        return try {
            store.dispatch(event)
            true
        } catch (e: ClientCoreException) {
            false
        }
    }
}
