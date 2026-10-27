package app.pointcard.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PointCardTheme { AppRoot() }
        }
    }
}

private const val NEW_CHAIN = "new"

@Composable
private fun AppRoot() {
    // null: 一覧 / NEW_CHAIN: 新規登録 / それ以外: 編集中のチェーンID
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val target = editing
    if (target == null) {
        ChainListScreen(onAdd = { editing = NEW_CHAIN }, onEdit = { editing = it })
    } else {
        key(target) {
            ChainEditScreen(chainId = target.takeIf { it != NEW_CHAIN }, onClose = { editing = null })
        }
    }
}
