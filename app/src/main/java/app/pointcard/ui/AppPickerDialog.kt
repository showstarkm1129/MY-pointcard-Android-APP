package app.pointcard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.pointcard.apps.AppIcon
import app.pointcard.apps.InstalledApp
import app.pointcard.apps.InstalledApps
import app.pointcard.data.normalizeName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 端末内のアプリを選ぶ。タップした順に番号が付き、その順でチェーンに追加される。
 * ほかのチェーンで使っているアプリ（dポイント・Ponta など）は先頭にまとめて出す。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPickerDialog(
    alreadyAdded: Set<String>,
    frequent: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<InstalledApp>) -> Unit,
) {
    val context = LocalContext.current
    val apps by produceState<List<InstalledApp>?>(null) {
        value = withContext(Dispatchers.Default) { InstalledApps.load(context) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val selected = remember { mutableStateListOf<InstalledApp>() }

    fun toggle(app: InstalledApp) {
        val i = selected.indexOfFirst { it.packageName == app.packageName }
        if (i >= 0) selected.removeAt(i) else selected.add(app)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("アプリを選ぶ") },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "閉じる") } },
                    actions = {
                        TextButton(onClick = { onConfirm(selected.toList()) }, enabled = selected.isNotEmpty()) {
                            Text(if (selected.isEmpty()) "追加" else "${selected.size}件を追加")
                        }
                    },
                )
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("アプリ名で検索") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
                val all = apps
                if (all == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else {
                    val q = normalizeName(query)
                    val matched = if (q.isEmpty()) all else all.filter {
                        normalizeName(it.label).contains(q) || it.packageName.contains(q)
                    }
                    val byPackage = matched.associateBy { it.packageName }
                    val frequentApps = frequent.mapNotNull { byPackage[it] }

                    LazyColumn(Modifier.fillMaxSize().imePadding()) {
                        if (frequentApps.isNotEmpty()) {
                            item { GroupHeader("ほかのチェーンで使用中") }
                            items(frequentApps, key = { "f:" + it.packageName }) { app ->
                                PickRow(app, selected, alreadyAdded, onToggle = { toggle(app) })
                            }
                            item { GroupHeader("すべてのアプリ") }
                        }
                        items(matched, key = { "a:" + it.packageName }) { app ->
                            PickRow(app, selected, alreadyAdded, onToggle = { toggle(app) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun PickRow(
    app: InstalledApp,
    selected: List<InstalledApp>,
    alreadyAdded: Set<String>,
    onToggle: () -> Unit,
) {
    val added = app.packageName in alreadyAdded
    val order = selected.indexOfFirst { it.packageName == app.packageName }
    ListItem(
        modifier = Modifier.clickable(enabled = !added, onClick = onToggle),
        leadingContent = { AppIcon(app.packageName, Modifier.size(40.dp)) },
        headlineContent = { Text(app.label) },
        supportingContent = if (added) {
            { Text("追加済み") }
        } else {
            null
        },
        trailingContent = {
            when {
                added -> {}
                order >= 0 -> Box(
                    Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${order + 1}", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
                }
                else -> Box(Modifier.size(28.dp).border(2.dp, MaterialTheme.colorScheme.outline, CircleShape))
            }
        },
    )
}
