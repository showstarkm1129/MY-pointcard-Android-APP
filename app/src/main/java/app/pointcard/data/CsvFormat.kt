package app.pointcard.data

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * PC の表計算ソフトで編集しやすい CSV 形式。1行 = チェーンの1アプリ。
 *
 * ```
 * チェーン名,別名,アプリ名,パッケージ名
 * ファミリーマート,FamilyMart|ファミマ,ファミペイ,jp.famima.famipay
 * ファミリーマート,,dポイントクラブ,com.nttdocomo.android.dpoint
 * ```
 *
 * - 同じチェーン名の行は1つのチェーンにまとめ、行の順がアプリの表示順になる
 * - 別名は「|」区切り。どの行に書いてもよい（まとめて足す）
 * - パッケージ名が空なら、アプリ名を端末内のアプリ名と照らして補う
 * - アプリ未設定のチェーンは、アプリ名・パッケージ名を空にした1行で表す
 */
/** 読み込み結果。skipped は端末内でアプリが見つからず飛ばした「チェーン名：アプリ名」 */
data class ImportResult(val data: AppData, val skipped: List<String> = emptyList())

object CsvFormat {
    val HEADER = listOf("チェーン名", "別名", "アプリ名", "パッケージ名")
    private const val ALIAS_SEPARATOR = "|"

    fun write(data: AppData): String {
        val rows = mutableListOf(HEADER)
        for (chain in data.chains) {
            val aliases = chain.aliases.joinToString(ALIAS_SEPARATOR)
            if (chain.apps.isEmpty()) {
                rows += listOf(chain.name, aliases, "", "")
            }
            chain.apps.forEachIndexed { i, app ->
                // 別名は最初の行にだけ書く
                rows += listOf(chain.name, if (i == 0) aliases else "", app.label, app.packageName)
            }
        }
        // Excel で開いたときに文字化けしないよう BOM を付け、改行は CRLF にする
        return "\uFEFF" + rows.joinToString("\r\n", postfix = "\r\n") { row -> row.joinToString(",") { quote(it) } }
    }

    /**
     * CSV を読む。resolveApp はアプリ名から端末内のアプリを探す（見つからなければ null）。
     * 見出し行が違うなど形式が合わなければ例外。
     */
    fun read(text: String, resolveApp: (label: String) -> AppRef?): ImportResult {
        val rows = parse(text.removePrefix("\uFEFF")).filter { row -> row.any { it.isNotBlank() } }
        require(rows.isNotEmpty() && rows.first().map { it.trim() }.take(HEADER.size) == HEADER) {
            "1行目が「${HEADER.joinToString(",")}」ではありません"
        }

        val chains = LinkedHashMap<String, Chain>()
        val skipped = mutableListOf<String>()
        for (row in rows.drop(1)) {
            val cell = { i: Int -> row.getOrNull(i)?.trim().orEmpty() }
            val name = cell(0)
            if (name.isEmpty()) continue
            val key = normalizeName(name)
            var chain = chains.getOrPut(key) { Chain(name = name) }

            val aliases = cell(1).split(ALIAS_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
            chain = chain.copy(aliases = chain.aliases + aliases)

            val label = cell(2)
            val packageName = cell(3)
            // パッケージ名が空なら端末内のアプリ名から補う。そのときの表示名は端末での名前にそろえる
            val app = when {
                packageName.isNotEmpty() -> AppRef(packageName, label.ifEmpty { packageName })
                label.isNotEmpty() -> resolveApp(label)
                else -> null
            }
            when {
                app != null -> chain = chain.copy(apps = chain.apps + app)
                label.isNotEmpty() -> skipped += "$name：$label"
            }
            chains[key] = chain
        }
        return ImportResult(AppData(chains = chains.values.map { it.cleaned() }), skipped)
    }

    private fun quote(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** RFC 4180 の CSV を行・列に分ける（引用符内のカンマ・改行・"" に対応） */
    private fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (text.getOrNull(i + 1) == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        row += field.toString()
                        field.clear()
                    }
                    '\r', '\n' -> {
                        if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                        row += field.toString()
                        field.clear()
                        rows += row
                        row = mutableListOf()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            rows += row
        }
        return rows
    }
}

/**
 * 読み込んだファイルの文字コードを判定して文字列にする。
 * UTF-8 として読めなければ Shift_JIS とみなす（日本語版 Excel の「CSV（コンマ区切り）」で保存した場合）。
 */
fun decodeText(bytes: ByteArray): String = try {
    Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
} catch (e: CharacterCodingException) {
    String(bytes, Charset.forName("windows-31j"))
}
