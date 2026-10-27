package app.pointcard

import app.pointcard.data.AppData
import app.pointcard.data.AppRef
import app.pointcard.data.Chain
import app.pointcard.data.CsvFormat
import app.pointcard.data.decodeText
import app.pointcard.data.normalizeName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvFormatTest {
    private val noApps: (String) -> AppRef? = { null }

    @Test
    fun roundTrip_keepsNamesAliasesAndAppOrder() {
        val data = AppData(
            chains = listOf(
                Chain(
                    name = "ファミリーマート",
                    aliases = listOf("FamilyMart", "ファミマ"),
                    apps = listOf(AppRef("jp.famipay", "ファミペイ"), AppRef("jp.dpoint", "dポイント")),
                ),
                Chain(name = "未設定チェーン"),
                // カンマ・引用符を含む名前も壊れない
                Chain(name = "A,B \"店\"", apps = listOf(AppRef("x.y", "アプリ,1"))),
            ),
        )
        val csv = CsvFormat.write(data)
        assertTrue(csv.startsWith("\uFEFFチェーン名,別名,アプリ名,パッケージ名\r\n"))

        val read = CsvFormat.read(csv, noApps)
        assertEquals(data.chains.map { it.copy(id = "") }, read.data.chains.map { it.copy(id = "") })
        assertEquals(emptyList<String>(), read.skipped)
    }

    @Test
    fun read_mergesRowsAndResolvesLabels() {
        val csv = """
            チェーン名,別名,アプリ名,パッケージ名
            ローソン,LAWSON,ｐｏｎｔａ,
            ローソン,ナチュラルローソン|LAWSON,dポイント,jp.dpoint
            ローソン,,存在しないアプリ,
        """.trimIndent()
        // 端末内のアプリ名と照らすのは呼び出し側（正規化して比較する）
        val installed = mapOf("ponta" to AppRef("jp.ponta", "Ponta"))
        val read = CsvFormat.read(csv) { label -> installed[normalizeName(label)] }

        val lawson = read.data.chains.single()
        assertEquals("ローソン", lawson.name)
        assertEquals(listOf("LAWSON", "ナチュラルローソン"), lawson.aliases)
        assertEquals(listOf(AppRef("jp.ponta", "Ponta"), AppRef("jp.dpoint", "dポイント")), lawson.apps)
        assertEquals(listOf("ローソン：存在しないアプリ"), read.skipped)
    }

    @Test(expected = IllegalArgumentException::class)
    fun read_rejectsUnknownHeader() {
        CsvFormat.read("name,apps\nA,B\n", noApps)
    }

    @Test
    fun decodeText_fallsBackToShiftJis() {
        val text = "チェーン名,別名,アプリ名,パッケージ名\r\nファミリーマート,,,\r\n"
        assertEquals(text, decodeText(text.toByteArray(charset("windows-31j"))))
        assertEquals(text, decodeText(text.toByteArray(Charsets.UTF_8)))
    }
}
