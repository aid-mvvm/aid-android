package dev.aidmvvm.android.compose

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.aidmvvm.android.ClientCoreModal
import dev.aidmvvm.android.ClientCoreModalPresentation
import dev.aidmvvm.android.ClientCoreNavigationAdapter
import dev.aidmvvm.android.ClientCoreNavigationState
import dev.aidmvvm.android.ClientCoreSnapshot
import dev.aidmvvm.android.ClientCoreStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <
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
> ClientCoreNavigation(
    store: ClientCoreStore<
        Snapshot, State, Revision, Event, DispatchOutcome, ObserverToken, CancelEffect, Failure>,
    adapter: ClientCoreNavigationAdapter<
        Snapshot, State, Revision, Event, DispatchOutcome, ObserverToken, CancelEffect, Failure,
        Route, Modal, Tab, Navigation>,
    tabs: List<Tab> = emptyList(),
    tabLabel: (Tab) -> String = { it.toString() },
    destination: @Composable (Route) -> Unit,
    modalContent: @Composable (Route, Int) -> Unit = { route, _ -> destination(route) },
    modifier: Modifier = Modifier,
) {
    // Subscribing here recomposes the UI whenever the store changes;
    // all rendered state is derived from the adapter, which reads the store.
    val currentState = store.state.collectAsState().value

    Column(modifier = modifier.fillMaxSize()) {
        BackHandler(
            enabled = adapter.canGoBack,
            onBack = {
                adapter.onSystemBack()
            },
        )

        key(currentState) {
            Box(modifier = Modifier.weight(1f)) {
                adapter.navigationState.activeStack.lastOrNull()?.let { route ->
                    destination(route)
                }
            }
        }

        if (tabs.isNotEmpty()) {
            NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = tab == adapter.activeTab,
                        onClick = { adapter.selectTab(tab) },
                        icon = { Text(tabLabel(tab)) },
                        label = { Text(tabLabel(tab)) },
                        modifier = Modifier.testTag("tab-$tab"),
                    )
                }
            }
        }
    }

    adapter.modals.forEachIndexed { index, modal ->
        val topRoute = modal.stack.lastOrNull()
        when (modal.modalPresentation) {
            ClientCoreModalPresentation.Sheet -> {
                ModalBottomSheet(
                    onDismissRequest = {
                        adapter.applyModalPresentationChange(index, false)
                    },
                ) {
                    BackHandler(
                        enabled = adapter.canGoBack,
                        onBack = {
                            adapter.onSystemBack()
                        },
                    )
                    topRoute?.let { route ->
                        modalContent(route, index)
                    }
                }
            }
            ClientCoreModalPresentation.FullScreen -> {
                Dialog(
                    onDismissRequest = { },
                    properties = DialogProperties(
                        dismissOnBackPress = false,
                        dismissOnClickOutside = false,
                        usePlatformDefaultWidth = false,
                    ),
                ) {
                    BackHandler(
                        enabled = adapter.canGoBack,
                        onBack = {
                            adapter.onSystemBack()
                        },
                    )
                    topRoute?.let { route ->
                        destination(route)
                    }
                }
            }
        }
    }
}
