package app.pointcard.data

import app.pointcard.nearby.NearbyPlace

/** 付近で当たった登録チェーンと、その一番近い店。place が null なのは前回の候補を出しているとき */
data class ChainMatch(val chain: Chain, val place: NearbyPlace?)

/** 候補画面に並べるアプリ1つ。どの店（チェーン）の候補として出たかを持つ */
data class Candidate(val app: AppRef, val chain: Chain, val place: NearbyPlace?)

/** 付近の店を登録チェーンに当て、チェーンごとに一番近い店だけ残して近い順に並べる */
fun matchPlaces(places: List<NearbyPlace>, chains: List<Chain>): List<ChainMatch> {
    val best = LinkedHashMap<String, ChainMatch>()
    for (place in places.sortedBy { it.distanceMeters }) {
        val chain = matchChain(place.name, chains) ?: continue
        if (chain.id !in best) best[chain.id] = ChainMatch(chain, place)
    }
    return best.values.toList()
}

/** チェーン内のアプリの並び：評価の点数が高い順、同点なら登録した順 */
fun rankApps(chain: Chain, feedback: Map<String, Feedback>): List<AppRef> =
    chain.apps.withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<AppRef>> { feedback[feedbackKey(chain.id, it.value.packageName)]?.score ?: 0 }
                .thenBy { it.index },
        )
        .map { it.value }

/**
 * 候補の並び：近い店のアプリが先、同じ店の中は rankApps の順。
 * 同じアプリが複数の店で当たったときは、一番近い店の候補として1回だけ出す。
 */
fun buildCandidates(
    matches: List<ChainMatch>,
    feedback: Map<String, Feedback>,
    isInstalled: (String) -> Boolean,
): List<Candidate> {
    val seen = mutableSetOf<String>()
    return matches
        .flatMap { m -> rankApps(m.chain, feedback).map { Candidate(it, m.chain, m.place) } }
        .filter { isInstalled(it.app.packageName) && seen.add(it.app.packageName) }
}

/** 店が見つからないとき：登録済みの全アプリを起動回数の多い順（同数なら登録順）に並べる */
fun fallbackCandidates(
    chains: List<Chain>,
    launches: Map<String, Int>,
    isInstalled: (String) -> Boolean,
): List<Candidate> =
    chains.flatMap { c -> c.apps.map { Candidate(it, c, null) } }
        .filter { isInstalled(it.app.packageName) }
        .distinctBy { it.app.packageName }
        .withIndex()
        .sortedWith(compareByDescending<IndexedValue<Candidate>> { launches[it.value.app.packageName] ?: 0 }.thenBy { it.index })
        .map { it.value }
