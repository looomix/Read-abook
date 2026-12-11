import java.util.Properties

plugins {
    id("com.android.application") version "8.6.1"
    id("org.jetbrains.kotlin.android") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.21"
}

// 发布签名：从 local.properties 或环境变量读取，缺失时自动跳过（产出未签名包）。
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun secret(key: String, env: String): String? =
    localProps.getProperty(key)?.takeIf { it.isNotBlank() } ?: System.getenv(env)?.takeIf { it.isNotBlank() }

val storePath = secret("readabook.storeFile", "READABOOK_STORE_FILE")
val hasKeystore = storePath != null && file(storePath).exists()

android {
    namespace = "com.readabook"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.readabook.readabook"
        // 书源规则要用 java.time 与 java.util.Base64，它们在 Android 上从 API 26 才有；
        // 原来写 24，装到 Android 7.x 会直接 NoClassDefFoundError，这里与 README 的 8.0+ 对齐。
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1.0-opt"
    }

    signingConfigs {
        if (hasKeystore) {
            create("release") {
                storeFile = file(storePath!!)
                storePassword = secret("readabook.storePassword", "READABOOK_STORE_PASSWORD")
                keyAlias = secret("readabook.keyAlias", "READABOOK_KEY_ALIAS")
                keyPassword = secret("readabook.keyPassword", "READABOOK_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            if (hasKeystore) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("src/main/AndroidManifest.xml")
            java.srcDirs("src/main/kotlin")
            res.srcDirs("src/main/res")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.compose.ui:ui:1.6.8")
    implementation("androidx.compose.ui:ui-tooling-preview:1.6.8")
    implementation("androidx.compose.material3:material3:1.2.1")
    implementation("androidx.compose.material:material-icons-extended:1.6.8")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.1")
    implementation("org.mozilla:rhino:1.7.15")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
