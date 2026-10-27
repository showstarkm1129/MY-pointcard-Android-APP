package app.pointcard

import app.pointcard.data.Chain
import app.pointcard.data.matchChain
import app.pointcard.data.normalizeName
import app.pointcard.nearby.guessChainName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NameMatchingTest {
    @Test
    fun guessChainName_dropsBranch() {
        assertEquals("セブン-イレブン", guessChainName("セブン-イレブン 渋谷道玄坂店"))
        assertEquals("スターバックス コーヒー", guessChainName("スターバックス コーヒー 渋谷店"))
        assertEquals("松屋", guessChainName("松屋　渋谷店"))
        assertEquals("マツモトキヨシ", guessChainName("マツモトキヨシ 渋谷店（2F）"))
        // 区切りがない・最後が「店」でないものはそのまま
        assertEquals("ドトールコーヒーショップ渋谷店", guessChainName("ドトールコーヒーショップ渋谷店"))
        assertEquals("ローソン ストア100", guessChainName("ローソン ストア100"))
    }

    @Test
    fun normalizeName_ignoresWidthCaseAndMarks() {
        assertEquals(normalizeName("セブンイレブン"), normalizeName("セブン－イレブン"))
        assertEquals(normalizeName("familymart"), normalizeName("ＦａｍｉｌｙＭａｒｔ"))
    }

    @Test
    fun matchChain_containsAndPrefersLongest() {
        val lawson = Chain(name = "ローソン")
        val lawson100 = Chain(name = "ローソンストア100")
        val seven = Chain(name = "セブンイレブン", aliases = listOf("7-Eleven"))
        val chains = listOf(lawson, lawson100, seven)

        assertEquals(lawson, matchChain("ローソン 渋谷駅前店", chains))
        assertEquals(lawson100, matchChain("ローソンストア100 渋谷店", chains))
        assertEquals(seven, matchChain("セブン-イレブン 渋谷道玄坂店", chains))
        assertEquals(seven, matchChain("7-Eleven Shibuya", chains))
        assertNull(matchChain("ファミリーマート 渋谷店", chains))
    }

    @Test
    fun matchChain_latinNamesNeedWordBoundary() {
        val ok = Chain(name = "オーケー", aliases = listOf("OK"))
        val lawson = Chain(name = "ローソン", aliases = listOf("LAWSON"))
        val chains = listOf(ok, lawson)

        // 単語の途中の「ok」には当たらない
        assertNull(matchChain("YANUK NEWoMan YOKOHAMA", chains))
        assertNull(matchChain("TOKYU STORE", chains))
        // 単語として出てくれば当たる（空白・記号・日本語・文字列の端が切れ目）
        assertEquals(ok, matchChain("OK ストア 横浜店", chains))
        assertEquals(ok, matchChain("OKストア", chains))
        assertEquals(ok, matchChain("Super-OK", chains))
        assertEquals(lawson, matchChain("LAWSON+toks 横浜駅店", chains))
        // 日本語の名前は今までどおり含まれていれば当たる
        assertEquals(ok, matchChain("オーケーみなとみらい店", chains))
    }
}
