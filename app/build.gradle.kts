import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
}

android {
    namespace = "de.dokumentenpilot.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "de.dokumentenpilot.app"
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 36
        versionCode = 56
        versionName = "1.26.22"
    }

    buildTypes {
        release {
            applicationIdSuffix = ".play"
            fun konfiguration(name: String): String =
                providers.gradleProperty(name).orElse("").get().also {
                    require(it.matches(Regex("[A-Za-z0-9:/._=+,\\-]*")))
                }
            resValue("string", "dp_app_label", "DokumentenPilot")
            val testAds = konfiguration("dpTestAds").ifEmpty { "false" }.toBooleanStrict()
            val liveAds = konfiguration("dpLiveAds").ifEmpty { "false" }.toBooleanStrict()
            require(!(testAds && liveAds)) { "Testanzeigen und Live-Anzeigen sind getrennte Build-Modi." }
            require(!liveAds || listOf("dpPlusGoogleClientId", "dpPlusIntegrityProject",
                "dpPlusVerifyUrl", "dpPlusPublicKey").all { konfiguration(it).isNotBlank() } &&
                konfiguration("dpPlusTest") != "true") { "Live-Anzeigen erfordern die produktive Plus-Prüfung." }
            manifestPlaceholders["dpAdMobAppId"] =
                if (testAds) "ca-app-pub-3940256099942544~3347511713" else "ca-app-pub-6525001351529551~6125722230"
            resValue("bool", "dp_testanzeigen", testAds.toString())
            resValue("bool", "dp_werbung_aktiv", (testAds || liveAds).toString())
            resValue("string", "dp_admob_banner_id", when {
                testAds -> "ca-app-pub-3940256099942544/9214589741"
                liveAds -> "ca-app-pub-6525001351529551/1631943453"
                else -> ""
            })
            resValue("bool", "plus_test_nachweis", providers.gradleProperty("dpPlusTest").orElse("false").get().also {
                require(it == "true" || it == "false")
            })
            resValue("string", "plus_google_client", konfiguration("dpPlusGoogleClientId"))
            resValue("string", "plus_integrity_project", konfiguration("dpPlusIntegrityProject"))
            resValue("string", "plus_pruef_url", konfiguration("dpPlusVerifyUrl"))
            resValue("string", "plus_pruef_schluessel", konfiguration("dpPlusPublicKey"))
        }
        debug {
            versionNameSuffix = "-test"
            resValue("string", "dp_app_label", "DokumentenPilot Test")
            resValue("bool", "dp_testanzeigen", "false")
            resValue("bool", "dp_werbung_aktiv", "false")
            resValue("bool", "plus_test_nachweis", "false")
            resValue("string", "plus_google_client", "")
            resValue("string", "plus_integrity_project", "")
            resValue("string", "plus_pruef_url", "")
            resValue("string", "plus_pruef_schluessel", "")
        }
    }

    sourceSets {
        getByName("debug").java.srcDir("src/standard/java")
        getByName("release").java.srcDir("src/standard/java")
    }

    if (providers.gradleProperty("dpDemo").orNull == "true") {
        buildTypes.create("demo") {
            initWith(buildTypes.getByName("debug"))
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-test-demo"
            resValue("string", "dp_app_label", "DokumentenPilot Demo")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { release ->
        release.outputs.forEach {
            it.versionName.set("1.26.29")
            it.versionCode.set(63)
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("com.android.billingclient:billing:8.3.0")
    releaseImplementation("androidx.credentials:credentials:1.5.0")
    releaseImplementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    releaseImplementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    releaseImplementation("com.google.android.play:integrity:1.4.0")
    releaseImplementation("com.google.android.gms:play-services-ads:24.7.0")
    releaseImplementation("com.google.android.ump:user-messaging-platform:3.2.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3:1.3.1")

    // Mehrseitiger Dokumentenscanner
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1")

    // Texterkennung für gescannte Dokumente
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    constraints {
        for (artifact in listOf("bcprov-jdk15to18", "bcpkix-jdk15to18", "bcutil-jdk15to18")) {
            implementation("org.bouncycastle:$artifact:1.87") {
                because("Keep the PDFBox Android cryptographic dependencies on a patched, consistent release")
            }
        }
    }
    // Lokale zusätzliche OCR; Sprachmodelle und Integration folgen separat.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")

    // Fingerabdruck und Geräte-PIN
    implementation("androidx.biometric:biometric:1.1.0")
}

 
// Pin official model bytes using Git blob identity and exact byte length.
val ocrModelle = layout.buildDirectory.dir("generated/ocrAssets")
val ocrModelleBereitstellen = tasks.register("ocrModelleBereitstellen") {
    val modelle = mapOf(
        "ara.traineddata" to (1432056 to "c8d129c67821c1592cac46836686b057ecc203dc"),
        "rus.traineddata" to (3861738 to "b146cb2263acbc6383f8e92ea0ce759537687bb8"),
        "ukr.traineddata" to (3825102 to "d02cf90b2911a3da66dac6ae380bcefb18dd7663"),
        "deu.traineddata" to (1525436 to "97ed7b2b60f2771c07040660ef0f6daf596dc7bf"),
        "eng.traineddata" to (4113088 to "bbef4675053b5b468cdb477053e28b1c698ba08e"),
        "LICENSE" to (11358 to "d645695673349e3947e8e5ae42332d0ac3164cd7")
    )
    val sha256Soll = mapOf(
        "ara.traineddata" to "e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729",
        "rus.traineddata" to "e16e5e036cce1d9ec2b00063cf8b54472625b9e14d893a169e2b0dedeb4df225",
        "ukr.traineddata" to "d59e53e2bded32f4445f124b4b00240fcac7e8044c003ab822ccb94f0b3db59b",
        "deu.traineddata" to "19d219bbb6672c869d20a9636c6816a81eb9a71796cb93ebe0cb1530e2cdb22d",
        "eng.traineddata" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
        "LICENSE" to "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30"
    )
    inputs.property("sha256", sha256Soll.toString())
    inputs.property("modelCommit", "65727574dfcd264acbb0c3e07860e4e9e9b22185")
    inputs.property("modelHashes", modelle.toString())
    outputs.dir(ocrModelle)
    doLast {
        val ordner = ocrModelle.get().dir("tessdata").asFile
        ordner.mkdirs()
        for ((name, daten) in modelle) {
            val (groesse, hash) = daten
            val url = URI("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/65727574dfcd264acbb0c3e07860e4e9e9b22185/$name").toURL()
            val bytes = url.openConnection().apply {
                connectTimeout = 30000
                readTimeout = 60000
            }.getInputStream().use { it.readNBytes(groesse + 1) }
            check(bytes.size == groesse) { "Invalid OCR model size: $name" }
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update("blob ${bytes.size}\u0000".toByteArray(Charsets.UTF_8))
            val actual = digest.digest(bytes).joinToString("") { "%02x".format(it) }
            check(actual == hash) { "Invalid OCR model Git blob: $name" }
            val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            check(sha256 == sha256Soll.getValue(name)) { "Invalid OCR asset SHA-256: $name" }
            logger.lifecycle("Verified OCR asset $name SHA-256: $sha256")
            ordner.resolve(name).writeBytes(bytes)
        }
    }
}
android.sourceSets.getByName("main").assets.srcDir(ocrModelle)
tasks.named("preBuild").configure { dependsOn(ocrModelleBereitstellen) }

// The offline marketing demo may only be distributed as an explicitly named APK.
tasks.matching { it.name == "bundleDemo" }.configureEach { enabled = false }
