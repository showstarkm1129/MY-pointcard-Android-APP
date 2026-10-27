package app.pointcard

import app.pointcard.data.AppRef
import app.pointcard.data.Chain
import app.pointcard.data.Feedback
import app.pointcard.data.buildCandidates
import app.pointcard.data.fallbackCandidates
import app.pointcard.data.feedbackKey
import app.pointcard.data.matchPlaces
import app.pointcard.data.rankApps
import app.pointcard.nearby.NearbyPlace
import org.junit.Assert.assertEquals
import org.junit.Test

class CandidatesTest {
    private val famipay = AppRef("famipay", "ファミペイ")
    private val dpoint = AppRef("dpoint", "dポイント")
    private val rakuten = AppRef("rakuten", "楽天ポイント")
    private val nanaco = AppRef("nanaco", "nanaco")

    private val famima = Chain(id = "fm", name = "ファミリーマート", apps = listOf(famipay, dpoint, rakuten))
    private val seven = Chain(id = "se", name = "セブン-イレブン", apps = listOf(nanaco, dpoint))
    private val chains = listOf(famima, seven)
    private val all: (String) -> Boolean = { true }

    @Test
    fun matchPlaces_nearestStorePerChainSortedByDistance() {
        val places = listOf(
            NearbyPlace("ファミリーマート 鶴屋町店", 94),
            NearbyPlace("個人経営の居酒屋", 10),
            NearbyPlace("セブン-イレブン 横浜店", 43),
            NearbyPlace("ファミリーマート 駅前店", 61),
        )
        val matches = matchPlaces(places, chains)
        assertEquals(listOf("se" to 43, "fm" to 61), matches.map { it.chain.id to it.place?.distanceMeters })
        assertEquals("ファミリーマート 駅前店", matches[1].place?.name)
    }

    @Test
    fun buildCandidates_nearFirstRegistrationOrderAndDedup() {
        val matches = matchPlaces(
            listOf(NearbyPlace("セブン-イレブン 横浜店", 43), NearbyPlace("ファミリーマート 駅前店", 61)),
            chains,
        )
        val candidates = buildCandidates(matches, emptyMap(), all)
        // dポイントは近いセブンの候補として1回だけ出る
        assertEquals(listOf("nanaco", "dpoint", "famipay", "rakuten"), candidates.map { it.app.packageName })
        assertEquals("se", candidates[1].chain.id)
    }

    @Test
    fun rankApps_feedbackReorders() {
        // 登録順はファミペイ → dポイント → 楽天
        assertEquals(listOf(famipay, dpoint, rakuten), rankApps(famima, emptyMap()))

        // ファミペイが使えなかった → 最後に下がる
        val bad = mapOf(feedbackKey("fm", "famipay") to Feedback(bad = 1))
        assertEquals(listOf(dpoint, rakuten, famipay), rankApps(famima, bad))

        // 楽天が使えた → 先頭に上がる
        val good = mapOf(feedbackKey("fm", "rakuten") to Feedback(good = 1))
        assertEquals(listOf(rakuten, famipay, dpoint), rankApps(famima, good))

        // 1回使えて1回使えなかった → 点数 -1 で下がる（使えなかったほうを重く見る）
        val mixed = mapOf(feedbackKey("fm", "famipay") to Feedback(good = 1, bad = 1))
        assertEquals(listOf(dpoint, rakuten, famipay), rankApps(famima, mixed))

        // 評価はチェーンごと。セブンでの評価はファミマの並びに影響しない
        val other = mapOf(feedbackKey("se", "famipay") to Feedback(bad = 3))
        assertEquals(listOf(famipay, dpoint, rakuten), rankApps(famima, other))
    }

    @Test
    fun buildCandidates_skipsUninstalled() {
        val matches = matchPlaces(listOf(NearbyPlace("ファミリーマート 駅前店", 61)), chains)
        val candidates = buildCandidates(matches, emptyMap()) { it != "famipay" }
        assertEquals(listOf("dpoint", "rakuten"), candidates.map { it.app.packageName })
    }

    @Test
    fun fallbackCandidates_byLaunchCountThenRegistrationOrder() {
        val launches = mapOf("rakuten" to 5, "nanaco" to 2)
        val candidates = fallbackCandidates(chains, launches, all)
        assertEquals(listOf("rakuten", "nanaco", "famipay", "dpoint"), candidates.map { it.app.packageName })
    }
}
