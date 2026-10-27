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
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 登録データを1つの JSON ファイルで持つ。
 * 件数は数百件程度の想定なので、全体をメモリに置いて変更のたびに丸ごと書き直す。
 */
class ChainRepository(private val file: AtomicFile) {
    private val mutex = Mutex()
    private val _data = MutableStateFlow(read())
    val data: StateFlow<AppData> = _data.asStateFlow()

    suspend fun upsert(chain: Chain) = update { d ->
        val i = d.chains.indexOfFirst { it.id == chain.id }
        val chains = if (i >= 0) d.chains.toMutableList().also { it[i] = chain } else d.chains + chain
        d.copy(chains = chains)
    }

    suspend fun delete(id: String) = update { d -> d.copy(chains = d.chains.filterNot { it.id == id }) }

    fun exportJson(): String = json.encodeToString(AppData.serializer(), _data.value)

    fun exportCsv(): String = CsvFormat.write(_data.value)

    /**
     * 書き出しファイル（JSON か CSV）を中身で判定して解釈する。形式が違えば例外。
     * resolveApp は CSV でパッケージ名が空の行を、アプリ名から補うのに使う。
     */
    fun parseFile(bytes: ByteArray, resolveApp: (label: String) -> AppRef?): ImportResult {
        val text = decodeText(bytes).removePrefix("\uFEFF")
        if (text.trimStart().startsWith("{")) return ImportResult(parse(text))
        return CsvFormat.read(text, resolveApp)
    }

    /** 書き出しファイルを解釈する。形式が違えば例外 */
    fun parse(text: String): AppData {
        val parsed = json.decodeFromString(AppData.serializer(), text)
        return parsed.copy(
            version = AppData.CURRENT_VERSION,
            chains = parsed.chains.distinctBy { it.id }.map { it.cleaned() }.filter { it.name.isNotEmpty() },
        )
    }

    /** 読み込んだデータで全体を置き換える */
    suspend fun replaceAll(imported: AppData) = update { imported }

    private suspend fun update(transform: (AppData) -> AppData) = mutex.withLock {
        val next = transform(_data.value)
        withContext(Dispatchers.IO) { write(next) }
        _data.value = next
    }

    private fun read(): AppData {
        if (!file.baseFile.exists()) return AppData()
        return try {
            json.decodeFromString(AppData.serializer(), file.readFully().decodeToString())
        } catch (e: Exception) {
            // 壊れたファイルを次の保存で上書きしないよう退避しておく
            val backup = File(file.baseFile.parentFile, "chains.broken-${System.currentTimeMillis()}.json")
            file.baseFile.copyTo(backup, overwrite = true)
            Log.e(TAG, "登録データを読めませんでした。${backup.name} に退避しました", e)
            AppData()
        }
    }

    private fun write(d: AppData) {
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(AppData.serializer(), d).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    companion object {
        private const val TAG = "ChainRepository"

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }
    }
}
