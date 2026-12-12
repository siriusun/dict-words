plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

val releaseStoreFile = providers.environmentVariable("LEXI_RELEASE_STORE_FILE").orNull
val releaseStorePassword = providers.environmentVariable("LEXI_RELEASE_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("LEXI_RELEASE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("LEXI_RELEASE_KEY_PASSWORD").orNull
val hasReleaseSigning = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
    .all { !it.isNullOrBlank() }

android {
    namespace = "com.lexi.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.lexi.android"
        minSdk = 37
        targetSdk = 37
        versionCode = providers.environmentVariable("LEXI_RELEASE_VERSION_CODE").orNull?.toInt() ?: 1
        versionName = providers.environmentVariable("LEXI_RELEASE_VERSION_NAME").getOrElse("0.1.0")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures { compose = true }
    sourceSets.getByName("test").resources.srcDir(rootProject.file("tests/fixtures"))
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(requireNotNull(releaseStoreFile))
                storePassword = requireNotNull(releaseStorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
            }
        }
    }
    buildTypes {
        getByName("release") {
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.icons)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.datastore.preferences)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.work.runtime)
    ksp(libs.room.compiler)
    testImplementation(libs.junit)
}
