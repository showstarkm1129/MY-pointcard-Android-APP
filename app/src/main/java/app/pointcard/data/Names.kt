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
    val place = normalizeName(placeName)
    return chains
        .flatMap { chain -> chain.allNames.map { normalizeName(it) to chain } }
        .filter { (n, _) -> n.isNotEmpty() && place.contains(n) }
        .maxByOrNull { (n, _) -> n.length }
        ?.second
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
