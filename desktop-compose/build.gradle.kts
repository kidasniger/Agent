import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// Compilation locale (sandbox Linux) et CI GitHub Actions (windows-latest).
// Le module reprend INTÉGRALEMENT le code Kotlin de l'app Android ZAgent
// (dépôt CodeAgent) avec une couche de compatibilité android.* (shims JVM).

plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
    id("org.jetbrains.compose") version "1.9.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
}


// Version de l'application : alignée sur la convention du dépôt Android
// (versionName = x.y.z, versionCode = N après -bN dans le tag de release).
val appVersionName = (project.findProperty("ZAGENT_VERSION_NAME") as String?) ?: "2.0.0"
val appVersionCode = (project.findProperty("ZAGENT_VERSION_CODE") as String?)?.toIntOrNull() ?: 2

dependencies {
    // Compose Desktop (runtime, foundation, material3, UI, icons)
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3-desktop:1.9.0")
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")

    // Navigation Compose multiplateforme (routes typées du NavHost Android)
    implementation("org.jetbrains.androidx.navigation:navigation-compose:2.9.0")

    // ViewModel / lifecycle multiplateforme (aligné sur Compose 1.9)
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    constraints {
        // Les poms -desktop de la ligne 2.9.x référencent des versions
        // androidx non publiées (2.9.2/2.9.4/…) : on force la 2.9.1 partout.
        implementation("androidx.lifecycle:lifecycle-common:2.9.1")
        implementation("androidx.lifecycle:lifecycle-common-jvm:2.9.1")
        implementation("androidx.lifecycle:lifecycle-viewmodel:2.9.1")
        implementation("androidx.lifecycle:lifecycle-viewmodel-desktop:2.9.1")
        implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.9.1")
        implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate-desktop:2.9.1")
        implementation("androidx.lifecycle:lifecycle-runtime:2.9.1")
        implementation("androidx.lifecycle:lifecycle-runtime-desktop:2.9.1")
        implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
        implementation("androidx.lifecycle:lifecycle-runtime-compose-desktop:2.9.1")
        implementation("androidx.savedstate:savedstate:1.3.0")
        implementation("androidx.savedstate:savedstate-desktop:1.3.0")
        implementation("androidx.savedstate:savedstate-jvm:1.3.0")
    }

    // Liquid Glass (Haze 2.1.0 — même version que l'app Android)
    implementation("dev.chrisbanes.haze:haze:2.1.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.1.0")

    // Réseau : OkHttp (identique à l'app Android) + zxing (QR codes)
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.google.zxing:core:3.5.4")

    // org.json (Android en fournit une copie ; JVM : artefact Maven)
    implementation("org.json:json:20240303")

    // Terminal réel (PTY) pour l'onglet Terminal de l'app
    implementation("org.jetbrains.pty4j:pty4j:0.14.0")

    // Sérialisation JSON (kotlinx.serialization — utilisée partout dans l'app)
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")

    // Tests (les tests JVM du dépôt Android sont portés)
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)
}

// 45k lignes de Kotlin : le compilateur exige un heap confortable — le heap
// est réglé via kotlin.daemon.jvmargs dans gradle.properties (3g).

compose.desktop {
    application {
        mainClass = "com.zagent.app.MainKt"

        buildTypes.release.proguard {
            // Pas de minification : conserver l'intégralité du code de l'app
            // (les données kotlinx.serialization l'exigent).
            isEnabled = false
        }

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "ZAgent"
            description = "Agent de code IA (port Windows de l'app Android ZAgent)"
            vendor = "kidasniger"
            copyright = "© 2026 kidasniger"
            version = appVersionName
            modules("java.net.http", "jdk.crypto.ec")
            // Windows : icône + raccourcis bureau et menu démarrer
            windows {
                console = false
                dirChooser = true
                perUserInstall = true
                shortcut = true
                menu = true
                menuGroup = "ZAgent"
                shortcutName = "ZAgent"
                upgradeUuid = "8f3e42d1-9b6c-4d9e-a5f2-7c1d84e6b3aa"
                iconFile = file("src/main/icon.ico")
            }
        }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-Xjvm-default=all",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi"
        )
    }
}

// Source sets : le code Android d'origine vit dans src/main/kotlin,
// la couche de compatibilité (shims android.*) dans src/main/compat.
sourceSets {
    main {
        kotlin {
            srcDir("src/main/kotlin")
            srcDir("src/main/compat")
        }
        resources.srcDir("src/main/resources")
    }
    test {
        kotlin.srcDir("src/test/kotlin")
    }
}

// Réglage mémoire pour le sandbox 4 Go (défaut : daemon Gradle à 1600m).
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach { }
