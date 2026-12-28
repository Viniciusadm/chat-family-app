import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val localProperties = Properties().apply {
    val content = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.orNull
    if (content != null) load(content.reader())
}

fun local(name: String): String? = localProperties.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }

fun quoted(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

fun firebaseValues(): Map<String, String> {
    val content = providers.fileContents(layout.projectDirectory.file("google-services.json")).asText.orNull ?: return emptyMap()
    val root = JsonSlurper().parseText(content) as Map<*, *>
    val project = root["project_info"] as Map<*, *>
    val client = (root["client"] as List<*>).map { it as Map<*, *> }.single()
    val apiKey = (client["api_key"] as List<*>).first() as Map<*, *>
    return mapOf(
        "google_app_id" to (client["client_info"] as Map<*, *>)["mobilesdk_app_id"],
        "gcm_defaultSenderId" to project["project_number"],
        "project_id" to project["project_id"],
        "google_api_key" to apiKey["current_key"],
    ).mapValues { it.value.toString() }
}

val releaseStoreFile = local("RELEASE_STORE_FILE")?.let(::file)?.takeIf { it.exists() }
val releaseStorePassword = local("RELEASE_STORE_PASSWORD")
val releaseKeyAlias = local("RELEASE_KEY_ALIAS")
val releaseKeyPassword = local("RELEASE_KEY_PASSWORD")
val releaseSigningReady = releaseStoreFile != null &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

val recordingProfile = providers.gradleProperty("recordingProfile").isPresent

android {
    namespace = "com.archieapps.chatapp"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.archieapps.chatapp"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "2.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        for ((name, value) in firebaseValues()) resValue("string", name, value)
        buildConfigField("String", "API_BASE_URL", quoted(local("API_BASE_URL") ?: "https://example.invalid"))
        buildConfigField("String", "API_WS_URL", quoted(local("API_WS_URL") ?: "wss://example.invalid/realtime"))
    }

    androidResources {
        localeFilters += "pt-rBR"
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = !recordingProfile
            isShrinkResources = !recordingProfile
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    sourceSets {
        for (name in listOf("test", "androidTest")) {
            getByName(name) {
                kotlin.directories.add("src/sharedTest/kotlin")
                resources.directories.add("src/sharedTest/resources")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/**/LICENSE*",
                "/META-INF/*.version",
                "/kotlin/**",
                "/DebugProbesKt.bin",
                "/kotlin-tooling-metadata.json",
                "/*.proto",
                "/firebase-*.properties",
                "/play-services-*.properties",
            )
        }
    }

    androidResources {
        ignoreAssetsPatterns += "PublicSuffixDatabase.list"
    }

    dependenciesInfo {
        includeInApk = false
    }
}

kotlin {
    jvmToolchain(17)
}

val requireReleaseSigning by tasks.registering {
    val ready = android.buildTypes.getByName("release").signingConfig?.storeFile?.exists() == true
    doLast {
        check(ready) {
            "Defina RELEASE_STORE_FILE, RELEASE_STORE_PASSWORD, RELEASE_KEY_ALIAS e RELEASE_KEY_PASSWORD em local.properties"
        }
    }
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(requireReleaseSigning) }

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.tink.android)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.firebase.messaging)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.sqlite.jdbc)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.junit)
}
