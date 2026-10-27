package app.pointcard.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pointcard.apps.AppIcon
import app.pointcard.apps.InstalledApps
import app.pointcard.data.AppRef
import app.pointcard.data.Chain
import app.pointcard.data.ImportResult
import app.pointcard.data.LocalState
import app.pointcard.data.normalizeName
import app.pointcard.localState
import app.pointcard.repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChainListScreen(onBack: () -> Unit, onAdd: () -> Unit, onEdit: (String) -> Unit) {
    val context = LocalContext.current
    val repo = context.repository
    val local = context.localState
    val data by repo.data.collectAsStateWithLifecycle()
    val localState by local.state.collectAsStateWithLifecycle()
    var choosingRadius by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var menuOpen by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<ImportResult?>(null) }

    fun export(uri: Uri?, content: () -> String) {
        if (uri == null) return
        scope.launch {
            val message = try {
                withContext(Dispatchers.IO) {
                    val out = context.contentResolver.openOutputStream(uri) ?: throw IOException("ファイルを開けません")
                    out.use { it.write(content().encodeToByteArray()) }
                }
                "${data.chains.size}件を書き出しました"
            } catch (e: Exception) {
                "書き出しに失敗しました: ${e.message}"
            }
            snackbar.showSnackbar(message)
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> export(uri) { repo.exportJson() } }
    val exportCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> export(uri) { repo.exportCsv() } }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                pendingImport = withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(uri) ?: throw IOException("ファイルを開けません")
                    val bytes = input.use { it.readBytes() }
                    // CSV でパッケージ名が空の行は、端末内のアプリ名と照らして補う
                    val byLabel = InstalledApps.load(context).associate { normalizeName(it.label) to AppRef(it.packageName, it.label) }
                    repo.parseFile(bytes) { label -> byLabel[normalizeName(label)] }
                }
            } catch (e: Exception) {
                snackbar.showSnackbar("読み込めませんでした: ${e.message}")
            }
        }
    }

    pendingImport?.let { imported ->
        val count = imported.data.chains.size
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("登録データを読み込む") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("いまの${data.chains.size}件を、ファイルの${count}件で置き換えます。")
                    if (imported.skipped.isNotEmpty()) {
                        Text(
                            "次のアプリは端末内に見つからないため登録しません：\n" +
                                imported.skipped.joinToString("\n") { "・$it" },
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    scope.launch {
                        repo.replaceAll(imported.data)
                        snackbar.showSnackbar("${count}件を読み込みました")
                    }
                }) { Text("置き換える") }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("やめる") } },
        )
    }

    if (choosingRadius) {
        RadiusDialog(
            current = localState.radiusMeters,
            onDismiss = { choosingRadius = false },
            onSelect = { r ->
                choosingRadius = false
                // 半径が変わったら、候補画面に戻ったときに検索し直す
                scope.launch { local.update { it.copy(radiusMeters = r, lastSearchedAt = 0) } }
            },
        )
    }

    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("チェーンの登録") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "候補に戻る") }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "メニュー") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("書き出し（CSV）") },
                                onClick = {
                                    menuOpen = false
                                    exportCsvLauncher.launch("pointcard-${LocalDate.now()}.csv")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("書き出し（JSON）") },
                                onClick = {
                                    menuOpen = false
                                    exportJsonLauncher.launch("pointcard-${LocalDate.now()}.json")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("読み込み（CSV・JSON）") },
                                onClick = {
                                    menuOpen = false
                                    importLauncher.launch(
                                        arrayOf(
                                            "text/csv", "text/comma-separated-values", "application/json",
                                            "text/plain", "application/octet-stream",
                                        ),
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("検索半径（${localState.radiusMeters}m）") },
                                onClick = {
                                    menuOpen = false
                                    choosingRadius = true
                                },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("追加") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (data.chains.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "まだ登録がありません。\n店の近くで「追加」→「近くの店から入力」を押すと、すぐ登録できます。",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding(),
                    // FAB に最後の行が隠れないように
                    bottom = padding.calculateBottomPadding() + 88.dp,
                ),
            ) {
                items(data.chains, key = { it.id }) { chain ->
                    ChainRow(chain, onClick = { onEdit(chain.id) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun ChainRow(chain: Chain, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(chain.name) },
        supportingContent = {
            Text(
                if (chain.apps.isEmpty()) "アプリ未設定" else chain.apps.joinToString("・") { it.label },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (chain.apps.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                chain.apps.take(4).forEach { AppIcon(it.packageName, Modifier.size(28.dp)) }
            }
        },
    )
}

@Composable
private fun RadiusDialog(current: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("検索半径") },
        text = {
            Column {
                LocalState.RADIUS_CHOICES.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(r) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = r == current, onClick = { onSelect(r) })
                        Text(if (r == LocalState.DEFAULT_RADIUS_METERS) "${r}m（標準）" else "${r}m")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("閉じる") } },
    )
}
