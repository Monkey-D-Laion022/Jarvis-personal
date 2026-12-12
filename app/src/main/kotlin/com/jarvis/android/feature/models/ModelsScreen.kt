package com.jarvis.android.feature.models

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jarvis.android.core.ai.DownloadState
import com.jarvis.android.core.ai.ModelSpec

@Composable
fun ModelsScreen(
    models: List<ModelSpec>,
    installedModelIds: Set<String>,
    selectedModelId: String?,
    isDownloading: Boolean,
    download: DownloadState?,
    onSelect: (String) -> Unit,
    onDownload: (ModelSpec) -> Unit,
    onImport: (Uri, ModelSpec) -> Unit,
    onDelete: (ModelSpec) -> Unit,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var importTarget by remember { mutableStateOf<ModelSpec?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = importTarget
        if (uri != null && target != null) onImport(uri, target)
        importTarget = null
    }

    LazyColumn(modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Modelos GGUF (en el teléfono)", style = MaterialTheme.typography.titleMedium)
            Text("Aviso: en esta versión el motor local está desactivado; Jarvis responde con el Modo Nube (Ajustes). Aquí solo se gestionan los archivos GGUF.", style = MaterialTheme.typography.bodySmall)
            Text("Descarga un modelo pequeño para chat 100% local. Recomendado para Redmi 14C: Qwen2.5 0.5B Q4_K_M.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onLoad, enabled = selectedModelId != null) { Text("Cargar") }
                OutlinedButton(onClick = onUnload) { Text("Descargar de RAM") }
            }
            if (download != null && !download.done && download.error == null) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { download.progress }, modifier = Modifier.fillMaxWidth())
                Text("${(download.bytesDownloaded / 1024 / 1024)} MB / ${(download.totalBytes / 1024 / 1024)} MB", style = MaterialTheme.typography.bodySmall)
            }
        }
        items(models, key = { it.id }) { spec ->
            val isInstalled = spec.id in installedModelIds
            val selected = spec.id == selectedModelId
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(spec.displayName, style = MaterialTheme.typography.titleSmall)
                    Text("${spec.sizeBytes / 1024 / 1024} MB · Licencia ${spec.license}")
                    Text(spec.notes, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!isInstalled) {
                            Button(onClick = { onDownload(spec) }, enabled = !isDownloading) { Text("Descargar") }
                            OutlinedButton(onClick = { importTarget = spec; launcher.launch(arrayOf("*/*")) }, enabled = !isDownloading) { Text("Importar GGUF") }
                        } else {
                            if (!selected) OutlinedButton(onClick = { onSelect(spec.id) }) { Text("Seleccionar") } else Text("Seleccionado", color = MaterialTheme.colorScheme.primary)
                            OutlinedButton(onClick = { onDelete(spec) }) { Text("Borrar") }
                        }
                    }
                }
            }
        }
        item {
            Text("Nota: los modelos se descargan de Hugging Face (conexión solo para descarga). La inferencia es local. No se probó en tu Redmi 14C desde este entorno.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
