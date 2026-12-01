import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Sur GitHub Actions, chaque build a un numéro qui augmente : Android accepte
// ainsi d'installer la nouvelle version par-dessus l'ancienne.
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "fr.scanmobile"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.scanmobile"
        minSdk = 26
        targetSdk = 36
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
    }

    signingConfigs {
        // Clé de signature fixe (appli perso, installée hors Play Store) : toutes les
        // versions sont signées pareil, donc les mises à jour s'installent sans
        // désinstaller l'appli ni perdre les réglages.
        create("perso") {
            storeFile = file("signing/scanmobile.jks")
            storePassword = "scanmobile"
            keyAlias = "scanmobile"
            keyPassword = "scanmobile"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("perso")
        }
        debug {
            signingConfig = signingConfigs.getByName("perso")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.logging.enabled", "false")
            // Le moteur graphique de Robolectric supporte mal plusieurs threads qui démarrent
            // en même temps : en test, un seul thread d'arrière-plan.
            it.systemProperty("kotlinx.coroutines.scheduler.core.pool.size", "1")
            it.systemProperty("kotlinx.coroutines.scheduler.max.pool.size", "1")
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")

    // Scanner de documents de Google (détection des bords, recadrage, filtres)
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")

    // Scanner maison : caméra en continu, contour détecté en direct
    val camerax = "1.4.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    // Miniatures
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Glisser-déposer pour réordonner les pages
    implementation("sh.calvin.reorderable:reorderable:2.5.1")

    testImplementation("junit:junit:4.13.2")
    // Tests de l'appli complète sur PC (sans téléphone) : Robolectric + Compose
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core-ktx:1.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
