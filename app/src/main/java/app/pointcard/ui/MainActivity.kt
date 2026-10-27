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
    // 起動直後は候補画面。登録画面はそこから開く
    var registering by rememberSaveable { mutableStateOf(false) }
    // null: 編集していない / NEW_CHAIN: 新規登録 / それ以外: 編集中のチェーンID
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val target = editing
    when {
        target != null -> key(target) {
            ChainEditScreen(chainId = target.takeIf { it != NEW_CHAIN }, onClose = { editing = null })
        }
        registering -> ChainListScreen(
            onBack = { registering = false },
            onAdd = { editing = NEW_CHAIN },
            onEdit = { editing = it },
        )
        else -> CandidateScreen(onOpenRegister = { registering = true })
    }
}
