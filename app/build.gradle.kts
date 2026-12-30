import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Clé de signature release, HORS dépôt et définitive : Android n'installe une mise à jour que si
// elle est signée par la même clé. Fichier de propriétés (storeFile, storePassword, keyAlias,
// keyPassword) lu à l'emplacement de la propriété Gradle `infusion.releaseSigning`, sinon
// ~/.android/infusion-release.properties. Absent : le release reste possible, non signé.
val releaseSigningProps = Properties().apply {
    val path = providers.gradleProperty("infusion.releaseSigning").orNull
        ?: "${System.getProperty("user.home")}/.android/infusion-release.properties"
    val f = file(path)
    if (f.exists()) f.inputStream().use { load(it) }
}
val hasReleaseSigning = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
    .all { !releaseSigningProps.getProperty(it).isNullOrBlank() }

android {
    namespace = "fr.theworms.infusion"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.theworms.infusion"
        minSdk = 33
        targetSdk = 36
        // Bump CONJOINT : versionName ET versionCode. Le numéro est commun à l'APK de GitHub et au paquet Google Play.
        versionCode = 28
        versionName = "0.1.27"

        // Vrai dans la seule variante « play » : les mises à jour viennent du Play Store, jamais de GitHub (règle de Google).
        buildConfigField("boolean", "PLAY_STORE", "false")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseSigningProps.getProperty("storeFile"))
                storePassword = releaseSigningProps.getProperty("storePassword")
                keyAlias = releaseSigningProps.getProperty("keyAlias")
                keyPassword = releaseSigningProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Paquet Google Play (`bundlePlay`) : l'APK de production, même nom de paquet et même clé, sans la mise à jour
        // par GitHub ni le droit d'installer des applis (cf. src/play/AndroidManifest.xml).
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            buildConfigField("boolean", "PLAY_STORE", "true")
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
    // L'app n'existe qu'en anglais et en français : les textes des bibliothèques dans d'autres langues ne partent pas, et
    // un téléphone réglé en allemand puis français prend le français.
    androidResources {
        localeFilters += listOf("en", "fr")
    }
    // Paquet Google Play : les deux langues partent sur tous les téléphones. Découpées par langue, l'anglais seul serait
    // installé sur un téléphone anglais, et le choix « Français » de l'app resterait sans effet.
    bundle {
        language { enableSplit = false }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    // Schémas Room exportés, lisibles par les tests de migration (MigrationTestHelper) le jour d'une v2.
    sourceSets["test"].assets.srcDir("$projectDir/schemas")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // Fiche d'un thé : photos et enregistrement en cours tenus par l'entrée de navigation (TeaEditWork).
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    // Captures des écrans en test JVM (Robolectric) : ComponentActivity de test et captureToImage.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.kotlinx.coroutines.test)
}
