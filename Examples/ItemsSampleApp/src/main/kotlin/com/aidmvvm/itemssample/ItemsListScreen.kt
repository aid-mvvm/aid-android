package com.aidmvvm.itemssample

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import uniffi.sample_client_core.ItemsListStatus

@Composable
fun ItemsListScreen(controller: ItemsSampleController) {
    val state by controller.store.state.collectAsState()
    val demoMode = controller.demoTour != null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (!demoMode) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ModeButton(
                    title = "Success",
                    mode = SampleTransportMode.Success,
                    selected = controller.mode == SampleTransportMode.Success,
                    testTag = "mode-success",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        controller.mode = SampleTransportMode.Success
                        controller.loadList()
                    },
                )
                ModeButton(
                    title = "Empty",
                    mode = SampleTransportMode.Empty,
                    selected = controller.mode == SampleTransportMode.Empty,
                    testTag = "mode-empty",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        controller.mode = SampleTransportMode.Empty
                        controller.loadList()
                    },
                )
                ModeButton(
                    title = "Error",
                    mode = SampleTransportMode.Error,
                    selected = controller.mode == SampleTransportMode.Error,
                    testTag = "mode-error",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        controller.mode = SampleTransportMode.Error
                        controller.loadList()
                    },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = { controller.loadList() },
                    modifier = Modifier.testTag("reload"),
                ) {
                    Text("Reload")
                }
                Button(
                    onClick = { controller.openDeepLink("aid://items/detail?id=item-2") },
                    modifier = Modifier.testTag("deep-link"),
                ) {
                    Text("Deep Link")
                }
            }
        }
        }

        Text(
            text = if (demoMode) "Weekend trips" else "Items",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp)
                .semantics { heading() },
        )

        HorizontalDivider()

        when (val listState = state.list) {
            is ItemsListStatus.Idle, is ItemsListStatus.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.semantics {
                                contentDescription = "Loading items"
                            },
                        )
                        Text("Loading items…")
                    }
                }
            }
            is ItemsListStatus.Empty -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "No items",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "There are no items to show right now.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        if (demoMode) {
                            Button(
                                onClick = { controller.loadList() },
                                modifier = Modifier.testTag("demo.items.retry"),
                            ) {
                                Text("Refresh")
                            }
                        } else {
                            Button(
                                onClick = { controller.loadList() },
                                modifier = Modifier.testTag("reload"),
                            ) {
                                Text("Reload")
                            }
                        }
                    }
                }
            }
            is ItemsListStatus.Error -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Unable to load items",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = listState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = { controller.loadList() },
                            modifier = Modifier.testTag("demo.items.retry"),
                        ) {
                            Text("Retry")
                        }
                    }
                }
            }
            is ItemsListStatus.Loaded -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("demo.items.list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(listState.items, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                                .testTag("demo.items.item.${item.id}")
                                .semantics(mergeDescendants = true) {
                                    contentDescription = item.title
                                }
                                .clickable { controller.openItem(item.id) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeButton(
    title: String,
    mode: SampleTransportMode,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.testTag(testTag),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            contentColor = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        ),
    ) {
        Text(
            text = title,
            maxLines = 1,
            softWrap = false,
        )
    }
}
