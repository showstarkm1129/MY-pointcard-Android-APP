plugins {
    id("com.android.application") version "9.4.1" apply false
    // AGP 9 は Kotlin を内蔵しているので kotlin-android は不要。Compose とシリアライズのコンパイラプラグインだけ足す
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21" apply false
}
