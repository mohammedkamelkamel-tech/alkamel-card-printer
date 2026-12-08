plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.alkamel.cardprinter"
    compileSdk = 35

    val baseVersionCode = 1000
    val explicitVersionCode = providers.gradleProperty("APP_VERSION_CODE").orNull?.toIntOrNull()
        ?: providers.environmentVariable("APP_VERSION_CODE").orNull?.toIntOrNull()
    val ciRunNumber = providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toIntOrNull()
    val computedVersionCode = (
        explicitVersionCode
            ?: if (ciRunNumber != null) baseVersionCode + ciRunNumber else baseVersionCode + 1
        ).coerceAtLeast(1)
    val computedVersionName = providers.gradleProperty("APP_VERSION_NAME").orNull
        ?.takeIf { it.isNotBlank() }
        ?: providers.environmentVariable("APP_VERSION_NAME").orNull?.takeIf { it.isNotBlank() }
        ?: "1.0.$computedVersionCode"

    defaultConfig {
        applicationId = "com.alkamel.cardprinter"
        minSdk = 24
        targetSdk = 35
        versionCode = computedVersionCode
        versionName = computedVersionName

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        val storeFilePath = providers.gradleProperty("RELEASE_STORE_FILE").orNull
            ?: providers.environmentVariable("RELEASE_STORE_FILE").orNull
        val storePasswordEnv = providers.gradleProperty("RELEASE_STORE_PASSWORD").orNull
            ?: providers.environmentVariable("RELEASE_STORE_PASSWORD").orNull
        val keyAliasEnv = providers.gradleProperty("RELEASE_KEY_ALIAS").orNull
            ?: providers.environmentVariable("RELEASE_KEY_ALIAS").orNull
        val keyPasswordEnv = (
            providers.gradleProperty("RELEASE_KEY_PASSWORD").orNull
                ?: providers.environmentVariable("RELEASE_KEY_PASSWORD").orNull
            )?.takeIf { it.isNotBlank() } ?: storePasswordEnv

        if (!storeFilePath.isNullOrBlank() &&
            !storePasswordEnv.isNullOrBlank() &&
            !keyAliasEnv.isNullOrBlank() &&
            !keyPasswordEnv.isNullOrBlank()
        ) {
            val resolvedStoreFile = file(storeFilePath)
            require(resolvedStoreFile.exists() && resolvedStoreFile.isFile) {
                "Configured RELEASE_STORE_FILE does not exist: ${resolvedStoreFile.absolutePath}"
            }
            create("release") {
                storeFile = resolvedStoreFile
                storePassword = storePasswordEnv
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    val unifiedSigningConfig = signingConfigs.findByName("release")
        ?: signingConfigs.getByName("debug")

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = unifiedSigningConfig
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            signingConfig = unifiedSigningConfig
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.material)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.biometric)
    implementation(libs.coil.compose)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.ui.tooling)
}
