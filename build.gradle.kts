plugins {
    id("com.android.application") version "8.13.2" apply false
    kotlin("jvm") version "2.3.21" apply false
    kotlin("android") version "2.3.21" apply false
    kotlin("plugin.serialization") version "2.3.21" apply false
    kotlin("plugin.compose") version "2.3.21" apply false
    id("com.ncorti.ktfmt.gradle") version "0.29.0"
}

allprojects {
    apply(plugin = "com.ncorti.ktfmt.gradle")
    ktfmt { kotlinLangStyle() }
}
