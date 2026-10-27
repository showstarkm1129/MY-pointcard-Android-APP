package app.pointcard.data

import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * 端末内だけで持つ状態（設定・使った記録・前回の候補）。登録データと違って書き出しには含めない。
 */
@Serializable
data class LocalState(
    val radiusMeters: Int = DEFAULT_RADIUS_METERS,
    /** 候補画面の表示。false = 簡略（アイコンのグリッド）、true = 詳細（店ごとの一覧。店を地図で開ける） */
    val detailMode: Boolean = false,
    /** パッケージ名 → 候補画面から起動した回数（店が見つからないときの並び順に使う） */
    val launches: Map<String, Int> = emptyMap(),
    /** feedbackKey(チェーンID, パッケージ名) → 使えた／使えなかったの回数 */
    val feedback: Map<String, Feedback> = emptyMap(),
    /** 前回の検索で当たったチェーンの ID（近い順）。Google の店情報は保存できないので自分の登録の ID だけ持つ */
    val lastMatchedChainIds: List<String> = emptyList(),
    val lastSearchedAt: Long = 0,
    /** 起動したまま評価を聞いていないアプリ */
    val pendingFeedback: PendingFeedback? = null,
) {
    companion object {
        const val DEFAULT_RADIUS_METERS = 150
        val RADIUS_CHOICES = listOf(100, 150, 200, 300)
    }
}

@Serializable
data class Feedback(val good: Int = 0, val bad: Int = 0) {
    /** 並び替えに使う点数。「使えなかった」は外れを引く手間が大きいので重くする */
    val score: Int get() = good - 2 * bad
}

@Serializable
data class PendingFeedback(
    val chainId: String,
    val chainName: String,
    val packageName: String,
    val label: String,
    val launchedAt: Long,
)

fun feedbackKey(chainId: String, packageName: String) = "$chainId/$packageName"

class LocalStateRepository(private val file: AtomicFile) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(read())
    val state: StateFlow<LocalState> = _state.asStateFlow()

    suspend fun update(transform: (LocalState) -> LocalState) = mutex.withLock {
        val next = transform(_state.value)
        withContext(Dispatchers.IO) { write(next) }
        _state.value = next
    }

    /**
     * 候補からアプリを起動した：回数を数え、askFeedback なら戻ってきたときに評価を聞けるようにしておく。
     * 前の評価が未回答のまま別のアプリを起動したら、前のものは聞かずに捨てる。
     */
    suspend fun recordLaunch(
        chain: Chain,
        app: AppRef,
        askFeedback: Boolean,
        now: Long = System.currentTimeMillis(),
    ) = update { s ->
        s.copy(
            launches = s.launches + (app.packageName to (s.launches[app.packageName] ?: 0) + 1),
            pendingFeedback = if (askFeedback) PendingFeedback(chain.id, chain.name, app.packageName, app.label, now) else null,
        )
    }

    /** 評価を聞いている画面から答えずに離れたら、その質問は取り下げる（since より前に起動した分だけ） */
    suspend fun dropFeedbackLaunchedBefore(since: Long) = update { s ->
        if (s.pendingFeedback != null && s.pendingFeedback.launchedAt < since) s.copy(pendingFeedback = null) else s
    }

    /** 評価を記録する。good = null は答えずに閉じた */
    suspend fun answerFeedback(good: Boolean?) = update { s ->
        val p = s.pendingFeedback ?: return@update s
        if (good == null) return@update s.copy(pendingFeedback = null)
        val key = feedbackKey(p.chainId, p.packageName)
        val old = s.feedback[key] ?: Feedback()
        val new = if (good) old.copy(good = old.good + 1) else old.copy(bad = old.bad + 1)
        s.copy(feedback = s.feedback + (key to new), pendingFeedback = null)
    }

    private fun read(): LocalState {
        if (!file.baseFile.exists()) return LocalState()
        return try {
            ChainRepository.json.decodeFromString(LocalState.serializer(), file.readFully().decodeToString())
        } catch (e: Exception) {
            // 失っても登録データは残る（使った記録が消えるだけ）ので、退避せず初期状態に戻す
            Log.e(TAG, "端末内の状態を読めませんでした", e)
            LocalState()
        }
    }

    private fun write(s: LocalState) {
        val out = file.startWrite()
        try {
            out.write(ChainRepository.json.encodeToString(LocalState.serializer(), s).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    companion object {
        private const val TAG = "LocalStateRepository"
    }
}
