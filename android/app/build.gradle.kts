import java.util.Properties

plugins { id("com.android.application") }

// The release key lives outside the project. Without it, builds are signed with your own debug key.
val signing = File(System.getProperty("user.home"), ".config/wifi-iiitk-signing/signing.properties")

android {
    namespace = "com.campus.wifilogin"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.campus.wifilogin"
        minSdk = 29
        // 37 needs a runtime permission to reach the login page on the local network.
        targetSdk = 36
        versionCode = 3
        versionName = "1.1"
    }
    signingConfigs {
        if (signing.exists()) create("release") {
            val values = Properties().apply { signing.inputStream().use(::load) }
            storeFile = file(values.getProperty("storeFile"))
            storePassword = values.getProperty("storePassword")
            keyAlias = values.getProperty("keyAlias")
            keyPassword = values.getProperty("storePassword")
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies { testImplementation("junit:junit:4.13.2") }
