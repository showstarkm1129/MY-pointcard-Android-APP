package app.pointcard.nearby

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.util.Log
import app.pointcard.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** 付近の店（Google Places の1件） */
data class NearbyPlace(
    /** Google での表示名。「ファミリーマート 渋谷駅前店」のように支店名を含む */
    val name: String,
    val distanceMeters: Int,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    /** Google の place ID（地図に出すときの識別用） */
    val id: String = "",
) {
    /** 支店名を落としたチェーン名の候補（登録時の初期値） */
    val chainName: String get() = guessChainName(name)
}

/** 「セブン-イレブン 渋谷道玄坂店」→「セブン-イレブン」。区切りがなければそのまま返す */
fun guessChainName(placeName: String): String {
    val withoutParen = placeName.replace(Regex("[（(].*?[）)]\\s*$"), "").trim()
    val parts = withoutParen.split(Regex("[\\s\\u3000]+"))
    return if (parts.size > 1 && parts.last().endsWith("店")) parts.dropLast(1).joinToString(" ") else withoutParen
}

class PlacesException(message: String) : IOException(message)

object NearbyPlaces {
    private const val TAG = "NearbyPlaces"
    private const val SEARCH_NEARBY_URL = "https://places.googleapis.com/v1/places:searchNearby"

    /** コンビニ・ドラッグストアなど、ポイントカードを出す機会が多い店 */
    private val RETAIL_TYPES = listOf(
        "convenience_store", "supermarket", "drugstore", "pharmacy",
        "department_store", "shopping_mall", "gas_station",
    )
    private val FOOD_TYPES = listOf("restaurant", "cafe")

    /**
     * 1回の検索は近い順に20件まで。駅前では同じビルの飲食店だけで枠が埋まり、
     * 少し離れたコンビニが漏れるので、種類ごとに分けて検索して合わせる（呼び出し回数は3倍になる）。
     */
    private val TYPE_GROUPS = listOf(
        RETAIL_TYPES to emptyList(),
        FOOD_TYPES to emptyList(),
        listOf("store") to RETAIL_TYPES + FOOD_TYPES,
    )

    val hasApiKey: Boolean get() = BuildConfig.MAPS_API_KEY.isNotBlank()

    /** 現在地。取れなければ null（呼ぶ前に位置情報の許可を確認しておくこと） */
    @SuppressLint("MissingPermission")
    suspend fun currentLocation(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java)
        val provider = listOf(
            LocationManager.FUSED_PROVIDER,
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
        ).firstOrNull { lm.hasProvider(it) && lm.isProviderEnabled(it) } ?: return null

        val fresh = withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                lm.getCurrentLocation(provider, signal, context.mainExecutor) { cont.resume(it) }
            }
        }
        return fresh ?: lm.getLastKnownLocation(provider)
    }

    /** 半径 radiusMeters 以内の店を近い順に返す（種類ごとに最大20件ずつ） */
    suspend fun search(context: Context, lat: Double, lon: Double, radiusMeters: Int): List<NearbyPlace> {
        if (!hasApiKey) throw PlacesException("APIキーが設定されていません（local.properties の MAPS_API_KEY）")
        val results = coroutineScope {
            TYPE_GROUPS.map { (included, excluded) ->
                async { runCatching { searchGroup(context, lat, lon, radiusMeters, included, excluded) } }
            }.awaitAll()
        }
        results.forEachIndexed { i, r ->
            r.exceptionOrNull()?.let { Log.w(TAG, "種類 $i の検索に失敗: ${it.message}") }
        }
        // 一部の種類だけ失敗したときは取れた分を返す。全部失敗したらエラーにする
        if (results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
        return results.flatMap { it.getOrDefault(emptyList()) }
            .distinctBy { it.name }
            .sortedBy { it.distanceMeters }
    }

    private suspend fun searchGroup(
        context: Context,
        lat: Double,
        lon: Double,
        radiusMeters: Int,
        includedTypes: List<String>,
        excludedTypes: List<String>,
    ): List<NearbyPlace> =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("includedTypes", JSONArray(includedTypes))
                .put("excludedTypes", JSONArray(excludedTypes))
                .put("maxResultCount", 20)
                .put("rankPreference", "DISTANCE")
                .put("languageCode", "ja")
                .put(
                    "locationRestriction",
                    JSONObject().put(
                        "circle",
                        JSONObject()
                            .put("center", JSONObject().put("latitude", lat).put("longitude", lon))
                            .put("radius", radiusMeters.toDouble()),
                    ),
                )
            val conn = (URL(SEARCH_NEARBY_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-Goog-Api-Key", BuildConfig.MAPS_API_KEY)
                // 課金は取得する項目で一番高い区分で決まる。表示名（Pro）・位置・ID だけにして Pro の範囲に収める
                setRequestProperty("X-Goog-FieldMask", "places.id,places.displayName,places.location")
                // キーの「Android アプリ」制限はこの2つのヘッダーで照合される
                setRequestProperty("X-Android-Package", context.packageName)
                setRequestProperty("X-Android-Cert", signingCertSha1(context))
            }
            try {
                conn.outputStream.use { it.write(body.toString().encodeToByteArray()) }
                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    val error = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val message = runCatching { JSONObject(error).getJSONObject("error").getString("message") }
                        .getOrDefault("")
                    throw PlacesException("HTTP ${conn.responseCode} $message".trim())
                }
                parse(conn.inputStream.bufferedReader().use { it.readText() }, lat, lon)
            } finally {
                conn.disconnect()
            }
        }

    private fun parse(body: String, lat: Double, lon: Double): List<NearbyPlace> {
        // 該当なしのときは places 自体が返らない
        val places = JSONObject(body).optJSONArray("places") ?: return emptyList()
        val result = mutableListOf<NearbyPlace>()
        for (i in 0 until places.length()) {
            val p = places.getJSONObject(i)
            val name = p.optJSONObject("displayName")?.optString("text").orEmpty().trim()
            val loc = p.optJSONObject("location") ?: continue
            if (name.isEmpty()) continue
            val distance = FloatArray(1)
            val placeLat = loc.getDouble("latitude")
            val placeLon = loc.getDouble("longitude")
            Location.distanceBetween(lat, lon, placeLat, placeLon, distance)
            result += NearbyPlace(name, distance[0].roundToInt(), placeLat, placeLon, p.optString("id"))
        }
        return result.sortedBy { it.distanceMeters }
    }

    /** 署名証明書の SHA-1（16進・コロンなし）。デバッグ版とリリース版で値が変わる */
    @Suppress("DEPRECATION")
    private fun signingCertSha1(context: Context): String {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val cert = info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray() ?: return ""
        return MessageDigest.getInstance("SHA-1").digest(cert).joinToString("") { "%02X".format(it) }
    }
}
