package app.pointcard.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.pointcard.data.Chain
import app.pointcard.data.matchChain
import app.pointcard.nearby.NearbyPlace
import app.pointcard.nearby.NearbyPlaces
import kotlinx.coroutines.CancellationException

/** 登録時に探す範囲。一覧画面の検索（150m）より少し広めにして候補を拾いやすくする */
private const val SEARCH_RADIUS_METERS = 200

private sealed interface NearbyState {
    data object Loading : NearbyState
    data class Done(val places: List<NearbyPlace>) : NearbyState
    data class Failed(val message: String) : NearbyState
}

/**
 * 現在地の近くにある店（Google Places）を一覧し、選ぶと支店名を落としたチェーン名を入れる。
 * Google の店名をもとに登録するので、あとの照合（店名に登録名が含まれるか）で取りこぼしにくい。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbyPlaceSheet(chains: List<Chain>, onDismiss: () -> Unit, onPick: (NearbyPlace) -> Unit) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<NearbyState>(NearbyState.Loading) }

    LaunchedEffect(attempt) {
        state = NearbyState.Loading
        state = try {
            val location = NearbyPlaces.currentLocation(context)
            if (location == null) {
                NearbyState.Failed("現在地を取得できませんでした。位置情報がオンになっているか確認してください。")
            } else {
                // 同じチェーンの店が並ぶと選びにくいので、チェーン名の候補ごとに一番近い店だけ残す
                val places = NearbyPlaces.search(context, location.latitude, location.longitude, SEARCH_RADIUS_METERS)
                NearbyState.Done(places.distinctBy { it.chainName })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NearbyState.Failed("近くの店を取得できませんでした（${e.message}）")
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                "近くの店（半径${SEARCH_RADIUS_METERS}m）",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            when (val s = state) {
                NearbyState.Loading -> Row(
                    Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Text("現在地と近くの店を確認しています…")
                }

                is NearbyState.Failed -> Retry(s.message, onRetry = { attempt++ })

                is NearbyState.Done -> if (s.places.isEmpty()) {
                    Retry("近くに店が見つかりませんでした。名前を直接入力してください。", onRetry = { attempt++ })
                } else {
                    LazyColumn(Modifier.heightIn(max = 480.dp)) {
                        items(s.places, key = { it.name }) { place ->
                            val owner = matchChain(place.name, chains)
                            ListItem(
                                modifier = Modifier.clickable { onPick(place) },
                                headlineContent = { Text(place.chainName) },
                                supportingContent = { Text("${place.name} · ${place.distanceMeters}m") },
                                trailingContent = if (owner != null) {
                                    {
                                        Text(
                                            "登録済み：${owner.name}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
            // Google の地図を出さずに Places のデータを表示するときは帰属表示が必要
            if (state is NearbyState.Done) {
                Text(
                    "Google Maps",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.End).padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun Retry(message: String, onRetry: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onRetry) { Text("もう一度探す") }
    }
}
