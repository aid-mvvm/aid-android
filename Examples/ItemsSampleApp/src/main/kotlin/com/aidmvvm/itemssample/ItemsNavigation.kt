package com.aidmvvm.itemssample

import dev.aidmvvm.android.ClientCoreModal
import dev.aidmvvm.android.ClientCoreModalPresentation
import dev.aidmvvm.android.ClientCoreNavigationState
import uniffi.aid_mvvm_router.ModalPresentation
import uniffi.aid_mvvm_router.TabId
import uniffi.sample_client_core.ItemsModalEntry
import uniffi.sample_client_core.ItemsNavigationState
import uniffi.sample_client_core.ItemsRoute

class ItemsModal(
    private val entry: ItemsModalEntry,
) : ClientCoreModal<ItemsRoute> {
    override val stack: List<ItemsRoute> = entry.stack
    override val modalPresentation: ClientCoreModalPresentation =
        when (entry.presentation) {
            ModalPresentation.SHEET -> ClientCoreModalPresentation.Sheet
            ModalPresentation.FULL_SCREEN -> ClientCoreModalPresentation.FullScreen
        }
}

class ItemsNavigation(
    private val state: ItemsNavigationState,
) : ClientCoreNavigationState<ItemsRoute, ItemsModal, TabId> {
    override val activeStack: List<ItemsRoute> = state.activeStack
    override val modals: List<ItemsModal> = state.modals.map(::ItemsModal)
    override val activeTab: TabId? = state.activeTab
}
