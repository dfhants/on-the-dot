package com.tubetimes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tubetimes.TubeApp
import com.tubetimes.domain.Format
import com.tubetimes.domain.Preset
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetsScreen(app: TubeApp, onBack: () -> Unit, onEdit: (String) -> Unit) {
    val presets by app.repo.presets.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf<Preset?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Presets") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { onEdit("") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add") })
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            itemsIndexed(presets, key = { _, p -> p.id }) { i, p ->
                Row(
                    Modifier.fillMaxWidth().clickable { onEdit(p.id) }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(presetLabel(p), style = MaterialTheme.typography.titleMedium)
                        Text(
                            Format.linesLabel(p.effectiveLineIds) + " · allowance ${p.allowanceSeconds}s",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    IconButton(onClick = { scope.launch { app.repo.movePreset(p.id, -1) } }, enabled = i > 0) {
                        Icon(Icons.Default.KeyboardArrowUp, "Move up")
                    }
                    IconButton(onClick = { scope.launch { app.repo.movePreset(p.id, 1) } }, enabled = i < presets.lastIndex) {
                        Icon(Icons.Default.KeyboardArrowDown, "Move down")
                    }
                    IconButton(onClick = { confirmDelete = p }) { Icon(Icons.Default.Delete, "Delete") }
                }
                HorizontalDivider()
            }
        }
    }

    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete preset?") },
            text = { Text(presetLabel(p)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { app.repo.deletePreset(p.id) }
                    confirmDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}
