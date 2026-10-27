package app.pointcard

import android.app.Application
import android.content.Context
import android.util.AtomicFile
import app.pointcard.data.ChainRepository
import app.pointcard.data.LocalStateRepository
import java.io.File

class PointCardApp : Application() {
    val repository by lazy { ChainRepository(AtomicFile(File(filesDir, "chains.json"))) }
    val localState by lazy { LocalStateRepository(AtomicFile(File(filesDir, "state.json"))) }
}

val Context.repository: ChainRepository
    get() = (applicationContext as PointCardApp).repository

val Context.localState: LocalStateRepository
    get() = (applicationContext as PointCardApp).localState
