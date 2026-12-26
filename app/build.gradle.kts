import java.util.Properties

// App module. Package id is a new one, not StbEmu's, so both apps can coexist.
// Target device: Fire TV AFTMA08C15, Android 11 (API 30), 32-bit ABI only.

plugins {
    alias(libs.plugins.android.application)
    // AGP 8.x does not compile Kotlin by itself; without this plugin the
    // Kotlin sources are silently skipped and the APK has no MainActivity.
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    // Room's annotation processor.
    alias(libs.plugins.ksp)
}

// Emit Java 17 bytecode to match compileOptions below. A toolchain is not used,
// so the build runs on Android Studio's bundled JDK without downloading another.
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose_compiler_config.conf"))
}

android {
    namespace = "io.github.ravindren_sm.cindercast"
    // The installed platform is android-37.0 (minor 0). Ask AGP for that exact release.
    compileSdk {
        version = release(37) {
            minorApiLevel = 0
        }
    }

    defaultConfig {
        applicationId = "io.github.ravindren_sm.openstream"
        // minSdk 25 keeps room for older Fire TV models; the test device is API 30.
        minSdk = 25
        targetSdk = 37
        // 0.3.0 is code 300: minor x 100 + patch, the same rule as .github/workflows/release.yml.
        versionCode = providers.gradleProperty("versionCode").orNull?.toIntOrNull() ?: 301
        versionName = providers.gradleProperty("versionName").orNull ?: "0.3.1"

        // The device has no 64-bit ABI, so ship the 32-bit ABI only. Pass -Pemulator=true for an arm64 emulator build.
        ndk {
            abiFilters += listOf("armeabi-v7a")
            if (providers.gradleProperty("emulator").isPresent) abiFilters += listOf("arm64-v8a")
        }
    }

    // Release signing. The key and its passwords live outside the repository (and outside any synced folder); this file only says where.
    // Without that file the release build is produced unsigned, so a fresh clone still builds. Never commit the key. Losing it means
    // every installed copy has to be uninstalled before an update can be installed.
    val releaseProps = Properties().apply {
        val path = System.getenv("CINDERCAST_RELEASE_PROPS") ?: System.getenv("OPENSTREAM_RELEASE_PROPS") ?: "${System.getProperty("user.home")}/.config/firetv-iptv/release/release.properties"
        val f = file(path)
        if (f.isFile) f.inputStream().use { load(it) }
    }
    signingConfigs {
        if (releaseProps.containsKey("storeFile")) create("release") {
            storeFile = file(releaseProps.getProperty("storeFile"))
            storePassword = releaseProps.getProperty("storePassword")
            keyAlias = releaseProps.getProperty("keyAlias")
            keyPassword = releaseProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug {
            // Side-by-side test install with its own empty storage, so a fake-portal run never
            // touches the real app's saved settings:  ./gradlew -PcheckSuffix=true :app:assembleDebug
            if (providers.gradleProperty("checkSuffix").isPresent) applicationIdSuffix = ".check"
        }
        release {
            // Smaller and harder to read: code and resource shrinking on. The debug logging, health sampler and probe screens are debug-only.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
            // The same side-by-side switch as debug, to test a release build next to the real install.
            if (providers.gradleProperty("checkSuffix").isPresent) applicationIdSuffix = ".check"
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
    }

    androidResources {
        localeFilters += listOf("en")
    }

    packaging {
        resources {
            excludes += listOf(
                "DebugProbesKt.bin",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.version",
                "META-INF/androidx/**/LICENSE.txt",
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)

    implementation(libs.tv.foundation)
    implementation(libs.tv.material)

    // Provider protocol (shared with the Mac probe) and the player.
    implementation(project(":provider"))
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)   // reads the online tag service's answers
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource.okhttp)

    // Profiles, favorites and watch history. Logic stays in plain Kotlin; Room is only the storage layer.
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.okhttp.mockwebserver)   // local fake portal; tests never touch the provider
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    constraints {
        // Android Studio's bundled JBR is JDK 25 (classfile version 69); Robolectric 4.14.1 ships ASM 9.7.1 which stops at 68.
        for (artifact in listOf("asm", "asm-commons", "asm-tree", "asm-util", "asm-analysis")) {
            testImplementation("org.ow2.asm:$artifact:9.8")
        }
    }
}

// Room exports its database structure as JSON so schema changes are visible in review and migrations can be tested.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
