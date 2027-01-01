package com.aidmvvm.itemssample

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.aidmvvm.android.compose.ClientCoreNavigation
import uniffi.sample_client_core.ItemsRoute
import uniffi.sample_client_core.ItemsListStatus
import uniffi.sample_client_core.ItemsEvent

@Composable
fun ItemsSampleRoot(controller: ItemsSampleController) {
    val state by controller.store.state.collectAsState()
    val demoMode = controller.demoTour != null

    LaunchedEffect(state.list) {
        if (!demoMode && state.list is ItemsListStatus.Idle) {
            controller.loadList()
        }
    }

    val isDarkTheme =
        (LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    val view = LocalView.current
    SideEffect {
        val window = (view.context as? android.app.Activity)?.window
        if (window != null) {
            val barColor = (if (isDarkTheme) darkColorScheme() else lightColorScheme()).background.toArgb()
            @Suppress("DEPRECATION")
            window.statusBarColor = barColor
            @Suppress("DEPRECATION")
            window.navigationBarColor = barColor
            val controllerCompat = WindowInsetsControllerCompat(window, view)
            controllerCompat.isAppearanceLightStatusBars = !isDarkTheme
            controllerCompat.isAppearanceLightNavigationBars = !isDarkTheme
        }
    }

    MaterialTheme(
        colorScheme = if (isDarkTheme) darkColorScheme() else lightColorScheme(),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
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
                modalContent = { route, _ ->
                    when (route) {
                        is ItemsRoute.List -> ModalListContent(controller = controller)
                        is ItemsRoute.Detail -> ItemDetailScreen(
                            itemId = route.itemId,
                            controller = controller,
                        )
                    }
                },
            )
            // Registered after ClientCoreNavigation so it takes priority.
            if (demoMode) {
                BackHandler(enabled = true) {
                    // Strict path: always deliver Back; mismatches fail in DemoTour.
                    controller.demoTour?.acceptUiEvent(ItemsEvent.Back)
                }
            } else {
                val navigation = state.navigation
                val isDetailTabRoot = navigation.activeStack.size <= 1 &&
                    navigation.modals.isEmpty() &&
                    navigation.currentRoute is ItemsRoute.Detail
                BackHandler(enabled = isDetailTabRoot) {
                    controller.goHome()
                }
            }
        }
    }
}

@Composable
private fun ModalListContent(controller: ItemsSampleController) {
    val state by controller.store.state.collectAsState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .testTag("demo.modal"),
    ) {
        Text(
            text = if (controller.demoTour != null) "Weekend trips" else "Items",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        when (val listState = state.list) {
            is ItemsListStatus.Loaded -> {
                Column {
                    listState.items.forEach { item ->
                        TextButton(
                            onClick = { controller.openItem(item.id) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("demo.items.item.${item.id}"),
                        ) {
                            Text(text = item.title)
                        }
                    }
                }
            }
            is ItemsListStatus.Empty -> {
                Text(text = "No items")
            }
            else -> {
                Text(text = "Loading items…")
            }
        }
        TextButton(
            onClick = { controller.dismissModal() },
            modifier = Modifier.testTag("demo.modal.dismiss"),
        ) {
            Text(text = "Done")
        }
    }
}
