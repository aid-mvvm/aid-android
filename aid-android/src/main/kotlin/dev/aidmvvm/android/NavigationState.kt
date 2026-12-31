package dev.aidmvvm.android

enum class ClientCoreModalPresentation {
    Sheet,
    FullScreen,
}

interface ClientCoreModal<Route> {
    val stack: List<Route>
    val modalPresentation: ClientCoreModalPresentation
}

interface ClientCoreNavigationState<Route, Modal : ClientCoreModal<Route>, Tab> {
    val activeStack: List<Route>
    val modals: List<Modal>
    val activeTab: Tab?
}

object NavigationStackDiff {
    fun <Route> root(stack: List<Route>): Route? = stack.firstOrNull()

    fun <Route> path(stack: List<Route>): List<Route> = stack.drop(1)

    fun <Route> popCount(renderedPath: List<Route>, updatedPath: List<Route>): Int? {
        if (updatedPath.size >= renderedPath.size) {
            return null
        }
        if (renderedPath.subList(0, updatedPath.size) != updatedPath) {
            return null
        }
        return renderedPath.size - updatedPath.size
    }
}
