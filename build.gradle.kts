buildscript {
    dependencies {
        // GeckoView needs a newer Kotlin than the one that ships with the Android plugin.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
}
