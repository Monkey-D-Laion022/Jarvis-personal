package com.jarvis.android.feature.memory

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun MemoryScreen(
    memories: List<String>,
    notes: List<String>,
    onSaveMemory: (String) -> Unit,
    onSaveNote: (String) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var memText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    LazyColumn(modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Memoria y notas (local)", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = memText, onValueChange = { memText = it }, label = { Text("Guardar recuerdo") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Button(onClick = { onSaveMemory(memText); memText = "" }) { Text("Guardar memoria") }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = noteText, onValueChange = { noteText = it }, label = { Text("Guardar nota") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Button(onClick = { onSaveNote(noteText); noteText = "" }) { Text("Guardar nota") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onRefresh) { Text("Actualizar") }
        }
        item { Text("Recuerdos", style = MaterialTheme.typography.titleSmall) }
        if (memories.isEmpty()) item { Text("Sin recuerdos todavía.", style = MaterialTheme.typography.bodySmall) }
        items(memories) { m -> Card(Modifier.fillMaxWidth()) { Text(m, Modifier.padding(10.dp)) } }
        item { Spacer(Modifier.height(8.dp)); Text("Notas", style = MaterialTheme.typography.titleSmall) }
        if (notes.isEmpty()) item { Text("Sin notas todavía.", style = MaterialTheme.typography.bodySmall) }
        items(notes) { n -> Card(Modifier.fillMaxWidth()) { Text(n, Modifier.padding(10.dp)) } }
    }
}
