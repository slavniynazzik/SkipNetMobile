import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Optional release signing: create keystore.properties in the project root with
// storeFile / storePassword / keyAlias / keyPassword. Without it the release
// build stays unsigned (debug builds are unaffected).
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

val ndkVersionName = "27.2.12479018"

android {
    namespace = "com.skipnet.mobile"
    compileSdk = 35
    ndkVersion = ndkVersionName

    defaultConfig {
        applicationId = "com.skipnet.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.2.0"

        vectorDrawables {
            useSupportLibrary = true
        }

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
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
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        // Extract native artifacts (including the ciadpi executable shipped as
        // libciadpi.so) so the binary lives on an executable filesystem path.
        jniLibs {
            useLegacyPackaging = true
        }
    }

    sourceSets.getByName("main") {
        jniLibs.srcDir(layout.buildDirectory.dir("generated/jniLibs"))
    }
}

// --- Native build (hev-socks5-tunnel JNI + ciadpi) -------------------------
val nativeOutDir = layout.buildDirectory.dir("native")
val generatedJniLibsDir = layout.buildDirectory.dir("generated/jniLibs")
val sdkComponents = androidComponents.sdkComponents

val ndkBuildTask = tasks.register<Exec>("ndkBuild") {
    group = "build"
    description = "Builds libskipnetdpi.so and the ciadpi executable with ndk-build"

    workingDir = file("src/main/cpp")
    val sdkDir = sdkComponents.sdkDirectory.get().asFile
    val ndkDir = File(sdkDir, "ndk/$ndkVersionName")
    val isWindows = System.getProperty("os.name").lowercase().contains("win")
    val ndkBuild = File(ndkDir, if (isWindows) "ndk-build.cmd" else "ndk-build")
    val outDir = nativeOutDir.get().asFile

    inputs.files(fileTree("src/main/cpp") { exclude("build/**") })
    inputs.dir(rootProject.file("third_party/hev-socks5-tunnel/src"))
    inputs.dir(rootProject.file("third_party/hev-socks5-tunnel/third-part"))
    inputs.dir(rootProject.file("third_party/byedpi"))
    outputs.dir(outDir)

    commandLine(
        ndkBuild.absolutePath,
        "NDK_PROJECT_PATH=.",
        "APP_BUILD_SCRIPT=Android.mk",
        "NDK_APPLICATION_MK=Application.mk",
        "NDK_OUT=${outDir.resolve("obj").absolutePath}",
        "NDK_LIBS_OUT=${outDir.resolve("libs").absolutePath}",
        "-j4",
    )
}

val prepareNativeLibsTask = tasks.register<Sync>("prepareNativeLibs") {
    group = "build"
    description = "Copies native outputs into the packaged jniLibs directory"
    dependsOn(ndkBuildTask)

    val libsDir = nativeOutDir.get().asFile.resolve("libs")
    from(libsDir) { include("**/libskipnetdpi.so") }
    from(libsDir) {
        include("**/ciadpi")
        rename { "libciadpi.so" }
    }
    into(generatedJniLibsDir.get().asFile)
}

tasks.matching { it.name.matches(Regex("merge.*JniLibFolders")) }.configureEach {
    dependsOn(prepareNativeLibsTask)
}

dependencies {
    implementation(project(":core"))

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")

    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
