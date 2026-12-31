package com.aidmvvm.itemssample

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalConfiguration
import dev.aidmvvm.android.compose.ClientCoreNavigation
import uniffi.sample_client_core.ItemsRoute
import uniffi.sample_client_core.ItemsListStatus

@Composable
fun ItemsSampleRoot(controller: ItemsSampleController) {
    val state by controller.store.state.collectAsState()

    LaunchedEffect(state.list) {
        if (state.list is ItemsListStatus.Idle) {
            controller.loadList()
        }
    }

    val isDarkTheme =
        (LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    MaterialTheme(
        colorScheme = if (isDarkTheme) darkColorScheme() else lightColorScheme(),
    ) {
        ClientCoreNavigation(
            store = controller.store,
            adapter = controller.adapter,
            destination = { route ->
                when (route) {
                    is ItemsRoute.List -> ItemsListScreen(controller = controller)
                    is ItemsRoute.Detail -> ItemDetailScreen(
                        itemId = route.itemId,
                        controller = controller,
                    )
                }
            },
        )
    }
}
