import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

fun localProp(key: String, defaultValue: String = ""): String =
    localProps.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() } ?: defaultValue

fun escapeBuildConfigString(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "com.tesla.aaprojection"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tesla.aaprojection"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.6.0"

        buildConfigField(
            "String",
            "DEFAULT_RELAY_URL",
            "\"${escapeBuildConfigString(localProp("tesla.relay.url", ""))}\""
        )
        buildConfigField(
            "String",
            "DEFAULT_LOCAL_DOMAIN",
            "\"${escapeBuildConfigString(localProp("tesla.local.domain", "local.example.com"))}\""
        )
        buildConfigField(
            "String",
            "DEFAULT_RELAY_TOKEN",
            "\"${escapeBuildConfigString(localProp("tesla.relay.token", ""))}\""
        )
        buildConfigField(
            "String",
            "DEFAULT_RELAY_VIEWER_PIN",
            "\"${escapeBuildConfigString(localProp("tesla.relay.pin", ""))}\""
        )
        buildConfigField(
            "String",
            "DEFAULT_CF_API_TOKEN",
            "\"${escapeBuildConfigString(localProp("tesla.cf.api_token", ""))}\""
        )
        buildConfigField(
            "String",
            "DEFAULT_CF_ZONE_ID",
            "\"${escapeBuildConfigString(localProp("tesla.cf.zone_id", ""))}\""
        )

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        val keystorePath = System.getenv("KEYSTORE_PATH")?.trim().orEmpty()
        if (keystorePath.isNotEmpty() && file(keystorePath).isFile) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD").orEmpty()
                keyAlias = System.getenv("KEY_ALIAS").orEmpty()
                keyPassword = System.getenv("KEY_PASSWORD").orEmpty()
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("release")?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.kotlin_module",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            )
        }
    }
}

dependencies {
    // AndroidX & Lifecycle
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)

    // Jetpack Compose Material 3
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Coroutines & Serialization
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Embedded Web & WebSocket Server (Ktor)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.network.tls.certificates)

    // AAP Protocol & TLS Primitives (Phase 2 & 3)
    implementation(libs.protobuf.javalite)
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.bouncycastle.bcpkix)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
