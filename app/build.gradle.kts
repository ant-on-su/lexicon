plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// versionName is the latest git tag (a leading "v" is dropped), or "0.0" if there are no tags yet.
val gitTagVersion = providers.exec {
    commandLine("git", "describe", "--tags", "--abbrev=0")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().removePrefix("v").ifEmpty { "0.0" } }

val appId = "io.github.ant_on_su.lexicon"

// The leaderboard's Firebase project, read from app/google-services.json (git-ignored) without the Google Services plugin.
// Without the file the values are empty, and the app runs with the leaderboard switched off.
val firebaseConfig: Map<String, String> = providers.fileContents(layout.projectDirectory.file("google-services.json")).asText
    .map { text ->
        val json = groovy.json.JsonSlurper().parseText(text) as Map<*, *>
        val client = (json["client"] as List<*>).map { it as Map<*, *> }.first {
            ((it["client_info"] as Map<*, *>)["android_client_info"] as Map<*, *>)["package_name"] == appId
        }
        mapOf(
            "FIREBASE_PROJECT_ID" to (json["project_info"] as Map<*, *>)["project_id"].toString(),
            "FIREBASE_APP_ID" to (client["client_info"] as Map<*, *>)["mobilesdk_app_id"].toString(),
            "FIREBASE_API_KEY" to ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"].toString(),
        )
    }
    .orElse(emptyMap())
    .get()

android {
    namespace = "com.example.lexicon"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // Hyphens aren't allowed in application IDs, hence ant_on_su.
        applicationId = appId
        minSdk = 34
        targetSdk = 37
        versionCode = 5
        versionName = gitTagVersion.get()

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        listOf("FIREBASE_PROJECT_ID", "FIREBASE_APP_ID", "FIREBASE_API_KEY").forEach { key ->
            buildConfigField("String", key, "\"${firebaseConfig[key].orEmpty()}\"")
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Demo word lists (one folder per language) are bundled as assets, until the user picks a word folder.
    sourceSets.getByName("main").assets.directories.add("demo")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.snakeyaml.engine)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
