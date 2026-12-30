buildscript {
    repositories { google(); mavenCentral() }
    // Newer than the Kotlin bundled with the Android plugin.
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.0") }
}
plugins { id("com.android.application") version "9.1.0" apply false }
