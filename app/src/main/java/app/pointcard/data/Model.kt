package app.pointcard.data

import kotlinx.serialization.Serializable
import java.util.UUID

/** 保存ファイル・書き出しファイル共通の形式 */
@Serializable
data class AppData(
    val version: Int = CURRENT_VERSION,
    val chains: List<Chain> = emptyList(),
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

/** チェーン（ファミリーマートなど）と、そこで出すアプリ */
@Serializable
data class Chain(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    /** 地図データの表記の揺れを吸収するための別名（FamilyMart など） */
    val aliases: List<String> = emptyList(),
    /** 出すアプリ。並び順がそのまま表示順 */
    val apps: List<AppRef> = emptyList(),
) {
    /** 照合に使う名前（登録名＋別名） */
    val allNames: List<String> get() = listOf(name) + aliases
}

/** アプリはパッケージ名で持つ。label は未インストール時の表示用 */
@Serializable
data class AppRef(
    val packageName: String,
    val label: String,
)
