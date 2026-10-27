package app.pointcard

import android.app.Application
import android.content.Context
import android.util.AtomicFile
import app.pointcard.data.ChainRepository
import java.io.File

class PointCardApp : Application() {
    val repository by lazy { ChainRepository(AtomicFile(File(filesDir, "chains.json"))) }
}

val Context.repository: ChainRepository
    get() = (applicationContext as PointCardApp).repository
