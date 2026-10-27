package app.pointcard.nearby

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/** 当たった店を Google マップ（アプリ）か Chrome で開く */
object MapLinks {
    private const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"
    private const val CHROME_PACKAGE = "com.android.chrome"

    /** Google マップの検索 URL。place ID があればその店をピンポイントで開く */
    fun placeUrl(place: NearbyPlace): Uri =
        Uri.parse("https://www.google.com/maps/search/").buildUpon()
            .appendQueryParameter("api", "1")
            .appendQueryParameter("query", place.name)
            .apply { if (place.id.isNotEmpty()) appendQueryParameter("query_place_id", place.id) }
            .build()

    /**
     * Chrome 用：Google 検索の「場所」タブ（地図にピンが立つ）。
     * Google マップの URL を Chrome に渡すと、Chrome がマップアプリに引き継いでしまうため使わない。
     */
    fun searchUrl(place: NearbyPlace): Uri =
        Uri.parse("https://www.google.com/search").buildUpon()
            .appendQueryParameter("q", place.name)
            .appendQueryParameter("tbm", "lcl")
            .build()

    fun openInGoogleMaps(context: Context, place: NearbyPlace): Boolean = open(context, placeUrl(place), GOOGLE_MAPS_PACKAGE)

    fun openInChrome(context: Context, place: NearbyPlace): Boolean = open(context, searchUrl(place), CHROME_PACKAGE)

    /** 指定のアプリで開く。入っていなければ、URL を開ける別のアプリ（ブラウザなど）に任せる */
    private fun open(context: Context, uri: Uri, packageName: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(Intent(intent).setPackage(packageName))
            true
        } catch (e: ActivityNotFoundException) {
            try {
                context.startActivity(intent)
                true
            } catch (e: ActivityNotFoundException) {
                false
            }
        }
    }
}
