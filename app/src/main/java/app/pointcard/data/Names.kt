package app.pointcard.data

import java.text.Normalizer

/** 表記の揺れとして無視する記号（「セブン-イレブン」と「セブンイレブン」を同じに扱う） */
private const val IGNORED_MARKS = "-‐‑–—・･.'’"

/** 照合用の正規化：全角半角・大文字小文字・空白・一部の記号の違いを無視する */
fun normalizeName(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase()
        .filterNot { it.isWhitespace() || it in IGNORED_MARKS }

/**
 * 店名（「ファミリーマート 渋谷駅前店」など）に登録名か別名が含まれるチェーンを返す。
 * 複数当たるときは一番長い名前で当たったものを選ぶ（「ローソン」と「ローソンストア100」など）。
 */
fun matchChain(placeName: String, chains: List<Chain>): Chain? {
    val place = NormalizedPlace(placeName)
    return chains
        .flatMap { chain -> chain.allNames.map { normalizeName(it) to chain } }
        .filter { (n, _) -> n.isNotEmpty() && place.containsName(n) }
        .maxByOrNull { (n, _) -> n.length }
        ?.second
}

private fun Char.isAsciiAlnum() = this in 'a'..'z' || this in '0'..'9'

/** normalizeName した店名と、取り除いた空白・記号の位置（＝単語の切れ目） */
private class NormalizedPlace(placeName: String) {
    val text: String
    private val breaks = mutableSetOf<Int>()

    init {
        val sb = StringBuilder()
        for (c in Normalizer.normalize(placeName, Normalizer.Form.NFKC).lowercase()) {
            if (c.isWhitespace() || c in IGNORED_MARKS) breaks += sb.length else sb.append(c)
        }
        text = sb.toString()
    }

    /**
     * name が含まれるか。英字・数字で始まる（終わる）名前は、前（後ろ）が単語の切れ目のときだけ当たりにする。
     * 「OK」が「YOKOHAMA」に当たらないように。日本語の名前は前後に何が続いても当たり。
     */
    fun containsName(name: String): Boolean {
        var i = text.indexOf(name)
        while (i >= 0) {
            val end = i + name.length
            val startOk = !name.first().isAsciiAlnum() || i == 0 || i in breaks || !text[i - 1].isAsciiAlnum()
            val endOk = !name.last().isAsciiAlnum() || end == text.length || end in breaks || !text[end].isAsciiAlnum()
            if (startOk && endOk) return true
            i = text.indexOf(name, i + 1)
        }
        return false
    }
}

/** 保存前の整形：前後の空白を除き、名前と重複する別名・重複アプリを落とす */
fun Chain.cleaned(): Chain {
    val trimmedName = name.trim()
    val seen = mutableSetOf(normalizeName(trimmedName))
    return copy(
        name = trimmedName,
        aliases = aliases.map { it.trim() }.filter { it.isNotEmpty() && seen.add(normalizeName(it)) },
        apps = apps.distinctBy { it.packageName },
    )
}

/** 正規化した名前 → その名前を持つチェーン */
fun nameIndex(chains: List<Chain>): Map<String, Chain> = buildMap {
    for (chain in chains) {
        for (n in chain.allNames) {
            if (n.isNotBlank()) putIfAbsent(normalizeName(n), chain)
        }
    }
}

/** draft の名前・別名のうち、ほかのチェーンでも使われているもの（名前 → 相手のチェーン名） */
fun findConflicts(draft: Chain, chains: List<Chain>): List<Pair<String, String>> {
    val index = nameIndex(chains.filter { it.id != draft.id })
    return draft.allNames
        .filter { it.isNotBlank() }
        .mapNotNull { n -> index[normalizeName(n)]?.let { n to it.name } }
}

/** ほかのチェーンでよく使われているアプリ（使用チェーン数の多い順） */
fun frequentPackages(chains: List<Chain>, excludeChainId: String): List<String> =
    chains.filter { it.id != excludeChainId }
        .flatMap { c -> c.apps.map { it.packageName } }
        .groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }
        .map { it.key }
