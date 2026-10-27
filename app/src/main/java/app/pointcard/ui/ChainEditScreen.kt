package app.pointcard.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pointcard.apps.AppIcon
import app.pointcard.apps.InstalledApps
import app.pointcard.data.AppRef
import app.pointcard.data.Chain
import app.pointcard.data.ChainRepository
import app.pointcard.data.cleaned
import app.pointcard.data.findConflicts
import app.pointcard.data.frequentPackages
import app.pointcard.data.normalizeName
import app.pointcard.repository
import kotlinx.coroutines.launch

/** 画面回転やプロセス再生成で編集中の内容を失わないための保存方法 */
private val ChainSaver = Saver<Chain, String>(
    save = { ChainRepository.json.encodeToString(Chain.serializer(), it) },
    restore = { ChainRepository.json.decodeFromString(Chain.serializer(), it) },
)

private fun List<AppRef>.move(from: Int, to: Int): List<AppRef> =
    toMutableList().apply { add(to, removeAt(from)) }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChainEditScreen(chainId: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val repo = context.repository
    val data by repo.data.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val original = rememberSaveable(saver = ChainSaver) {
        chainId?.let { id -> repo.data.value.chains.firstOrNull { it.id == id } } ?: Chain()
    }
    if (chainId != null && original.id != chainId) {
        // 編集しようとしたチェーンが見つからない（読み込みで置き換わった等）
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val isNew = chainId == null

    var draft by rememberSaveable(stateSaver = ChainSaver) { mutableStateOf(original) }
    var aliasInput by rememberSaveable { mutableStateOf("") }
    // 追加できなかった理由。キーボードに隠れないよう入力欄の下に出す
    var aliasNotice by remember { mutableStateOf<String?>(null) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var showNearby by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val conflicts = remember(draft, data) { findConflicts(draft, data.chains) }
    val frequent = remember(data) { frequentPackages(data.chains, excludeChainId = draft.id) }

    fun requestClose() {
        if (draft != original || aliasInput.isNotBlank()) confirmDiscard = true else onClose()
    }

    fun addAlias() {
        val alias = aliasInput.trim()
        if (alias.isEmpty()) return
        if (draft.allNames.any { normalizeName(it) == normalizeName(alias) }) {
            // 全角半角・大文字小文字だけの違いは照合で同じ扱いになるので足さない
            aliasNotice = "「$alias」は名前か別名に入っているものと同じです"
        } else {
            draft = draft.copy(aliases = draft.aliases + alias)
        }
        aliasInput = ""
    }

    fun save() {
        // 入力欄に打ったまま「追加」を押し忘れた別名も拾う
        val pending = aliasInput.trim()
        val toSave = (if (pending.isEmpty()) draft else draft.copy(aliases = draft.aliases + pending)).cleaned()
        scope.launch {
            try {
                repo.upsert(toSave)
                onClose()
            } catch (e: Exception) {
                snackbar.showSnackbar("保存できませんでした: ${e.message}")
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.any { it }) {
            showNearby = true
        } else {
            scope.launch { snackbar.showSnackbar("位置情報が許可されていないため、近くの店を探せません") }
        }
    }

    fun openNearby() {
        val granted = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (granted) {
            showNearby = true
        } else {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }

    BackHandler { requestClose() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "チェーンを追加" else "チェーンを編集") },
                navigationIcon = {
                    IconButton(onClick = { requestClose() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "戻る")
                    }
                },
                actions = {
                    TextButton(onClick = { save() }, enabled = draft.name.isNotBlank()) { Text("保存") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(onClick = { openNearby() }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.LocationOn, null)
                Spacer(Modifier.width(8.dp))
                Text("近くの店から入力")
            }
            OutlinedTextField(
                value = draft.name,
                onValueChange = { draft = draft.copy(name = it) },
                label = { Text("チェーン名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            SectionTitle("別名", "店名にこのどれかが含まれていれば候補にします（例：FamilyMart）")
            if (draft.aliases.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    draft.aliases.forEach { alias ->
                        InputChip(
                            selected = false,
                            onClick = { draft = draft.copy(aliases = draft.aliases - alias) },
                            label = { Text(alias) },
                            trailingIcon = { Icon(Icons.Default.Close, "外す", Modifier.size(18.dp)) },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = aliasInput,
                onValueChange = {
                    aliasInput = it
                    aliasNotice = null
                },
                label = { Text("別名を追加") },
                singleLine = true,
                isError = aliasNotice != null,
                supportingText = if (aliasNotice != null) {
                    { Text(aliasNotice.orEmpty()) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { addAlias() }),
                trailingIcon = {
                    IconButton(onClick = { addAlias() }, enabled = aliasInput.isNotBlank()) {
                        Icon(Icons.Default.Add, "別名を追加")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            conflicts.forEach { (name, owner) ->
                Text(
                    "「$name」は「$owner」にも登録されています",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            SectionTitle("出すアプリ", "上から順に表示します")
            draft.apps.forEachIndexed { i, app ->
                AppOrderRow(
                    index = i,
                    app = app,
                    canMoveUp = i > 0,
                    canMoveDown = i < draft.apps.lastIndex,
                    onMoveUp = { draft = draft.copy(apps = draft.apps.move(i, i - 1)) },
                    onMoveDown = { draft = draft.copy(apps = draft.apps.move(i, i + 1)) },
                    onRemove = { draft = draft.copy(apps = draft.apps.filterIndexed { j, _ -> j != i }) },
                )
            }
            Button(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(8.dp))
                Text("アプリを追加")
            }

            if (!isNew) {
                TextButton(
                    onClick = { confirmDelete = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.align(Alignment.End),
                ) { Text("このチェーンを削除") }
            }
        }
    }

    if (showPicker) {
        AppPickerDialog(
            alreadyAdded = draft.apps.map { it.packageName }.toSet(),
            frequent = frequent,
            onDismiss = { showPicker = false },
            onConfirm = { picked ->
                draft = draft.copy(apps = draft.apps + picked.map { AppRef(it.packageName, it.label) })
                showPicker = false
            },
        )
    }

    if (showNearby) {
        NearbyPlaceSheet(
            chains = data.chains.filter { it.id != draft.id },
            onDismiss = { showNearby = false },
            onPick = { place ->
                // 名前を入力済みなら、選んだ店のチェーン名は別名として足す
                draft = if (draft.name.isBlank()) {
                    draft.copy(name = place.chainName)
                } else {
                    draft.copy(aliases = draft.aliases + place.chainName).cleaned()
                }
                showNearby = false
            },
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("変更を破棄しますか？") },
            confirmButton = { TextButton(onClick = onClose) { Text("破棄する") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("編集を続ける") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("「${original.name}」を削除しますか？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        repo.delete(original.id)
                        onClose()
                    }
                }) { Text("削除する") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("やめる") } },
        )
    }
}

@Composable
private fun SectionTitle(title: String, note: String) {
    Column(Modifier.padding(top = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AppOrderRow(
    index: Int,
    app: AppRef,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val installed = remember(app.packageName) { InstalledApps.isInstalled(context, app.packageName) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${index + 1}", Modifier.width(24.dp), style = MaterialTheme.typography.titleSmall)
        AppIcon(app.packageName, Modifier.size(36.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!installed) {
                Text("未インストール", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        IconButton(onClick = onMoveUp, enabled = canMoveUp) { Icon(Icons.Default.KeyboardArrowUp, "上へ") }
        IconButton(onClick = onMoveDown, enabled = canMoveDown) { Icon(Icons.Default.KeyboardArrowDown, "下へ") }
        IconButton(onClick = onRemove) { Icon(Icons.Default.Close, "外す") }
    }
}
