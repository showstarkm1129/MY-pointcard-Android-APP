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
}
