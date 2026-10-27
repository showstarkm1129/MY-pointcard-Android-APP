package app.pointcard.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.pointcard.apps.AppIcon
import app.pointcard.apps.InstalledApps
import app.pointcard.data.Candidate
import app.pointcard.data.ChainMatch
import app.pointcard.data.PendingFeedback
import app.pointcard.data.buildCandidates
import app.pointcard.data.fallbackCandidates
import app.pointcard.data.matchPlaces
import app.pointcard.localState
import app.pointcard.nearby.MapLinks
import app.pointcard.nearby.NearbyPlace
import app.pointcard.nearby.NearbyPlaces
import app.pointcard.repository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 前回の検索からこれだけ経っていたら、画面に戻ったときに検索し直す */
private const val RESEARCH_AFTER_MS = 2 * 60 * 1000L

/** 起動してからこれより後に戻ってきたら、評価は聞かない（何の話か分からなくなるため） */
private const val FEEDBACK_EXPIRES_MS = 60 * 60 * 1000L

/** 簡略モードのグリッドの列数（ホーム画面と同じくらい） */
private const val GRID_COLUMNS = 4

private val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

private fun hasLocationPermission(context: Context) =
    LOCATION_PERMISSIONS.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

/** 簡略モードへ切り替えるボタンのアイコン（四つの四角）。標準のアイコン集にないので描く */
private val GridIcon: ImageVector = materialIcon(name = "PointCard.Grid") {
    materialPath {
        for ((x, y) in listOf(4f to 4f, 13f to 4f, 4f to 13f, 13f to 13f)) {
            moveTo(x, y)
            horizontalLineToRelative(7f)
            verticalLineToRelative(7f)
            horizontalLineToRelative(-7f)
            close()
        }
    }
}

private sealed interface SearchStatus {
    data object Idle : SearchStatus
    data object Searching : SearchStatus
    data class Done(val storeCount: Int) : SearchStatus
    data class Failed(val message: String) : SearchStatus
}

/** 画面に出す候補の出どころ */
private enum class Source { NEARBY, PREVIOUS, FALLBACK }

/**
 * 起動直後の画面。付近の店で使えるアプリを並べ、タップ1回で起動する。
 * 簡略モードはホーム画面のようなアイコンのグリッド、詳細モードは店ごとの一覧（店を地図で開ける）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CandidateScreen(onOpenRegister: () -> Unit) {
    val context = LocalContext.current
    val repo = context.repository
    val local = context.localState
    val data by repo.data.collectAsStateWithLifecycle()
    val state by local.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var hasPermission by remember { mutableStateOf(hasLocationPermission(context)) }
    // この起動中に検索で当たったチェーン（店の位置つき）。null はまだ検索していない
    var matches by remember { mutableStateOf<List<ChainMatch>?>(null) }
    var status by remember { mutableStateOf<SearchStatus>(SearchStatus.Idle) }

    suspend fun search() {
        if (status == SearchStatus.Searching) return
        status = SearchStatus.Searching
        status = try {
            val location = NearbyPlaces.currentLocation(context)
            if (location == null) {
                SearchStatus.Failed("現在地を取得できませんでした")
            } else {
                val places = NearbyPlaces.search(context, location.latitude, location.longitude, local.state.value.radiusMeters)
                val found = matchPlaces(places, repo.data.value.chains)
                matches = found
                local.update { s ->
                    s.copy(lastMatchedChainIds = found.map { it.chain.id }, lastSearchedAt = System.currentTimeMillis())
                }
                SearchStatus.Done(found.size)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SearchStatus.Failed("近くの店を取得できませんでした（${e.message}）")
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = hasLocationPermission(context)
    }

    // 画面を開くたび（ほかのアプリから戻ったときも）に、必要なら検索し直す
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, hasPermission) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val returnedAt = System.currentTimeMillis()
            hasPermission = hasLocationPermission(context)
            val stale = returnedAt - local.state.value.lastSearchedAt > RESEARCH_AFTER_MS
            if (hasPermission && repo.data.value.chains.isNotEmpty() && (matches == null || stale)) {
                launch { search() }
            }
            try {
                awaitCancellation()
            } finally {
                // 評価は戻ってきた直後の1回だけ聞く。答えずに離れたら取り下げる
                // （ここで別のアプリを起動した場合は、その分の質問が新しく入るので残る）
                withContext(NonCancellable) { local.dropFeedbackLaunchedBefore(returnedAt) }
            }
        }
    }

    // 登録の変更（アプリの並び替えなど）をすぐ反映するため、チェーンは最新の登録データから引き直す
    val chainsById = data.chains.associateBy { it.id }
    val installed = remember(data) {
        data.chains.flatMap { c -> c.apps.map { it.packageName } }.distinct()
            .filter { InstalledApps.isInstalled(context, it) }.toSet()
    }
    val nearby = matches?.mapNotNull { m -> chainsById[m.chain.id]?.let { m.copy(chain = it) } }
    val previous = state.lastMatchedChainIds.mapNotNull { chainsById[it] }.map { ChainMatch(it, null) }
    val (source, candidates) = run {
        val fromNearby = nearby?.let { buildCandidates(it, state.feedback) { p -> p in installed } }.orEmpty()
        val fromPrevious = buildCandidates(previous, state.feedback) { p -> p in installed }
        when {
            fromNearby.isNotEmpty() -> Source.NEARBY to fromNearby
            nearby == null && fromPrevious.isNotEmpty() -> Source.PREVIOUS to fromPrevious
            else -> Source.FALLBACK to fallbackCandidates(data.chains, state.launches) { p -> p in installed }
        }
    }

    fun open(candidate: Candidate) {
        if (!InstalledApps.launch(context, candidate.app.packageName)) {
            scope.launch { snackbar.showSnackbar("「${candidate.app.label}」を起動できませんでした") }
            return
        }
        // 店で当たった候補だけ、戻ってきたときに「使えたか」を聞く
        scope.launch { local.recordLaunch(candidate.chain, candidate.app, askFeedback = source != Source.FALLBACK) }
    }

    fun openMap(place: NearbyPlace, inChrome: Boolean) {
        val opened = if (inChrome) MapLinks.openInChrome(context, place) else MapLinks.openInGoogleMaps(context, place)
        if (!opened) scope.launch { snackbar.showSnackbar("地図を開けるアプリがありません") }
    }

    fun answer(good: Boolean?) {
        scope.launch {
            local.answerFeedback(good)
            if (good != null) snackbar.showSnackbar("次からの並び順に反映します")
        }
    }

    val pending = state.pendingFeedback?.takeIf { System.currentTimeMillis() - it.launchedAt < FEEDBACK_EXPIRES_MS }
    val header = Header(
        status = status,
        source = source,
        radius = state.radiusMeters,
        pending = pending,
        needsPermission = !hasPermission,
        isEmpty = candidates.isEmpty(),
        onRetry = { scope.launch { search() } },
        onAnswer = ::answer,
        onRequestPermission = { permissionLauncher.launch(LOCATION_PERMISSIONS) },
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ポイントカード") },
                actions = {
                    IconButton(onClick = { scope.launch { local.update { it.copy(detailMode = !it.detailMode) } } }) {
                        if (state.detailMode) {
                            Icon(GridIcon, "簡略表示に切り替える")
                        } else {
                            Icon(Icons.AutoMirrored.Filled.List, "詳細表示に切り替える")
                        }
                    }
                    if (hasPermission && data.chains.isNotEmpty()) {
                        IconButton(onClick = { scope.launch { search() } }, enabled = status != SearchStatus.Searching) {
                            if (status == SearchStatus.Searching) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, "検索し直す")
                            }
                        }
                    }
                    IconButton(onClick = onOpenRegister) { Icon(Icons.Default.Edit, "チェーンの登録") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding(),
            bottom = padding.calculateBottomPadding() + 16.dp,
        )
        when {
            data.chains.isEmpty() -> EmptyRegistration(Modifier.padding(padding), onOpenRegister)
            state.detailMode -> DetailList(contentPadding, header, source, candidates, ::open, ::openMap)
            else -> SimpleGrid(contentPadding, header, source, candidates, ::open)
        }
    }
}

/** 一覧の上に出す、状態の表示・評価・許可のお願い（両モード共通） */
private class Header(
    val status: SearchStatus,
    val source: Source,
    val radius: Int,
    val pending: PendingFeedback?,
    val needsPermission: Boolean,
    val isEmpty: Boolean,
    val onRetry: () -> Unit,
    val onAnswer: (Boolean?) -> Unit,
    val onRequestPermission: () -> Unit,
) {
    /** 表示する部品のキーを順に返す（グリッドでも一覧でも同じものを全幅で並べる） */
    val partKeys: List<String>
        get() = buildList {
            add("status")
            pending?.let { add("feedback:${it.launchedAt}") }
            if (needsPermission) add("permission")
            if (isEmpty) add("empty")
        }
}

@Composable
private fun HeaderPart(key: String, h: Header) {
    when {
        key == "status" -> StatusLine(h.status, h.source, h.radius, h.onRetry)
        key.startsWith("feedback:") -> h.pending?.let { FeedbackCard(it, h.onAnswer) }
        key == "permission" -> PermissionCard(h.onRequestPermission)
        key == "empty" -> Text(
            "起動できるアプリがありません。登録したアプリがこの端末に入っているか確認してください。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 24.dp),
        )
    }
}

/** 簡略モード：アイコンだけのグリッド。一番上（左上）の候補は背景色で目立たせる */
@Composable
private fun SimpleGrid(
    contentPadding: PaddingValues,
    header: Header,
    source: Source,
    candidates: List<Candidate>,
    onOpen: (Candidate) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(GRID_COLUMNS),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        fullWidthItems(header)
        itemsIndexed(candidates, key = { _, c -> c.app.packageName }) { i, c ->
            AppTile(c, highlighted = i == 0, onClick = { onOpen(c) })
        }
        if (source == Source.NEARBY) item(span = { GridItemSpan(maxLineSpan) }) { Attribution() }
    }
}

private fun LazyGridScope.fullWidthItems(header: Header) {
    for (key in header.partKeys) {
        item(key = key, span = { GridItemSpan(maxLineSpan) }) { HeaderPart(key, header) }
    }
}

@Composable
private fun AppTile(c: Candidate, highlighted: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (highlighted) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon(c.app.packageName, Modifier.size(56.dp))
        Spacer(Modifier.height(6.dp))
        Text(
            c.app.label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 詳細モード：店ごとにまとめた一覧。店の見出しから Google マップか Chrome でその店を開ける */
@Composable
private fun DetailList(
    contentPadding: PaddingValues,
    header: Header,
    source: Source,
    candidates: List<Candidate>,
    onOpen: (Candidate) -> Unit,
    onOpenMap: (NearbyPlace, inChrome: Boolean) -> Unit,
) {
    // candidates は近い店の順に並んでいるので、出てきた順に店ごとにまとめる
    val groups = candidates.groupBy { it.chain.id }.values.toList()
    LazyColumn(contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        fullWidthItems(header)
        groups.forEachIndexed { gi, group ->
            val first = group.first()
            item(key = "store:" + first.chain.id) {
                StoreHeader(
                    chainName = first.chain.name,
                    // 店で当たっていない（よく使う順の）ときは見出しに店名を出さない
                    place = first.place,
                    showChainName = source != Source.FALLBACK,
                    onOpenMap = onOpenMap,
                )
            }
            group.forEachIndexed { i, c ->
                item(key = c.app.packageName) {
                    if (gi == 0 && i == 0) {
                        TopCandidate(c, onClick = { onOpen(c) })
                    } else {
                        CandidateRow(c, onClick = { onOpen(c) })
                    }
                }
            }
        }
        if (source == Source.NEARBY) item { Attribution() }
    }
}

private fun LazyListScope.fullWidthItems(header: Header) {
    for (key in header.partKeys) item(key = key) { HeaderPart(key, header) }
}

@Composable
private fun StoreHeader(
    chainName: String,
    place: NearbyPlace?,
    showChainName: Boolean,
    onOpenMap: (NearbyPlace, inChrome: Boolean) -> Unit,
) {
    if (!showChainName) {
        Spacer(Modifier.height(4.dp))
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.LocationOn, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(4.dp))
            Text(chainName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (place != null) {
                Text("${place.distanceMeters}m", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (place != null) {
            Text(
                place.name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 22.dp),
            )
            Row(Modifier.padding(start = 22.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { onOpenMap(place, false) }, label = { Text("Google マップ") })
                AssistChip(onClick = { onOpenMap(place, true) }, label = { Text("Chrome") })
            }
        }
    }
}

@Composable
private fun Attribution() {
    // 店名・距離は Google Places のデータなので帰属表示を出す
    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.CenterEnd) {
        Text("Google Maps", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun storeLine(c: Candidate): String =
    if (c.place != null) "${c.chain.name} · ${c.place.distanceMeters}m" else c.chain.name

@Composable
private fun StatusLine(status: SearchStatus, source: Source, radius: Int, onRetry: () -> Unit) {
    val text = when (status) {
        SearchStatus.Searching -> if (source == Source.PREVIOUS) "前回の候補を表示中。現在地から${radius}m以内を検索しています…" else "現在地から${radius}m以内を検索しています…"
        is SearchStatus.Done -> if (status.storeCount > 0) {
            "${radius}m以内で登録済みの店が${status.storeCount}件見つかりました"
        } else {
            "${radius}m以内に登録済みの店はありません。よく使う順に表示しています"
        }
        is SearchStatus.Failed -> status.message + "。よく使う順に表示しています"
        SearchStatus.Idle -> when (source) {
            Source.PREVIOUS -> "前回の候補を表示しています"
            else -> "よく使う順に表示しています"
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (status is SearchStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (status is SearchStatus.Failed) TextButton(onClick = onRetry) { Text("再検索") }
    }
}

@Composable
private fun TopCandidate(c: Candidate, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(c.app.packageName, Modifier.size(72.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(c.app.label, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(storeLine(c), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "開く", Modifier.size(32.dp))
        }
    }
}

@Composable
private fun CandidateRow(c: Candidate, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { AppIcon(c.app.packageName, Modifier.size(48.dp)) },
        headlineContent = { Text(c.app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(storeLine(c)) },
    )
}

@Composable
private fun FeedbackCard(p: PendingFeedback, onAnswer: (Boolean?) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(p.packageName, Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("「${p.label}」は使えましたか？", style = MaterialTheme.typography.titleSmall)
                    Text(p.chainName, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { onAnswer(null) }) { Icon(Icons.Default.Close, "答えずに閉じる") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(end = 12.dp)) {
                Button(onClick = { onAnswer(true) }, modifier = Modifier.weight(1f)) { Text("使えた") }
                OutlinedButton(onClick = { onAnswer(false) }, modifier = Modifier.weight(1f)) { Text("使えなかった") }
            }
        }
    }
}

@Composable
private fun PermissionCard(onRequest: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.LocationOn, null)
            Spacer(Modifier.width(12.dp))
            Text("近くの店を探すには位置情報の許可が必要です", Modifier.weight(1f))
            TextButton(onClick = onRequest) { Text("許可する") }
        }
    }
}

@Composable
private fun EmptyRegistration(modifier: Modifier, onOpenRegister: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "まだ登録がありません。\nよく行く店のチェーンと、そこで出すアプリを登録してください。",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(16.dp))
        Button(onClick = onOpenRegister) { Text("チェーンを登録する") }
    }
}
