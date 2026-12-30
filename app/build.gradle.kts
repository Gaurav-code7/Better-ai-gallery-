plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val enableVulkan = (project.findProperty("enableVulkan")?.toString() ?: "false").toBoolean()
val vulkanGlslc = project.findProperty("vulkanGlslc")?.toString()?.takeIf { it.isNotBlank() }
val vulkanIncludeDir = project.findProperty("vulkanIncludeDir")?.toString()?.takeIf { it.isNotBlank() }
val enableTtsEngine = (project.findProperty("enableTtsEngine")?.toString()
    ?: if (file("src/main/cpp/tts_engine/CMakeLists.txt").exists() &&
        file("src/main/cpp/onnxruntime-android").exists()) "true" else "false").toBoolean()
val abisProp = project.findProperty("abis")?.toString()?.takeIf { it.isNotBlank() }
    ?: if (enableVulkan) "arm64-v8a" else "arm64-v8a,x86_64"
val abiList = abisProp.split(",").map { it.trim() }.filter { it.isNotEmpty() }

// Optional stable release signing. When a keystore is provided (locally via
// -PkeystoreFile/-PkeystorePassword/-PkeyAlias/-PkeyPassword, or in CI via the
// KEYSTORE_FILE / KEYSTORE_PASSWORD / KEYSTORE_ALIAS / KEY_PASSWORD env vars),
// the release build is signed with it so APKs update in place. Without one,
// release builds fall back to the debug key and still install normally.
val ksPath = project.findProperty("keystoreFile")?.toString()
    ?: System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val ksPassword = project.findProperty("keystorePassword")?.toString()
    ?: System.getenv("KEYSTORE_PASSWORD")
val ksAlias = project.findProperty("keyAlias")?.toString()
    ?: System.getenv("KEYSTORE_ALIAS")
val ksKeyPassword = project.findProperty("keyPassword")?.toString()
    ?: System.getenv("KEY_PASSWORD")
val useReleaseSigning = !ksPath.isNullOrBlank() && file(ksPath).exists()

android {
    namespace = "com.localmind.app"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.localmind.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 210
        versionName = "2.1.0"

        buildConfigField("boolean", "VULKAN_COMPILED", enableVulkan.toString())
        buildConfigField("boolean", "TTS_COMPILED", enableTtsEngine.toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk { abiFilters.clear(); abiFilters += abiList }

        externalNativeBuild {
            cmake {
                val args = mutableListOf(
                    "-DGGML_VULKAN=${if (enableVulkan) "ON" else "OFF"}",
                    "-DTTS_ENGINE_ENABLED=${if (enableTtsEngine) "ON" else "OFF"}",
                    "-DGGML_NATIVE=OFF",
                    "-DGGML_OPENMP=OFF",
                    "-DGGML_BACKEND_DL=OFF",
                    "-DBUILD_SHARED_LIBS=OFF",
                    "-DCMAKE_POSITION_INDEPENDENT_CODE=ON",
                    "-DLLAMA_CURL=OFF",
                    "-DLLAMA_BUILD_COMMON=OFF",
                    "-DLLAMA_BUILD_TOOLS=OFF",
                    "-DLLAMA_BUILD_EXAMPLES=OFF",
                    "-DLLAMA_BUILD_TESTS=OFF",
                    "-DLLAMA_BUILD_SERVER=OFF",
                    "-DANDROID_STL=c++_static",
                    "-DCMAKE_BUILD_TYPE=Release"
                )
                if (enableVulkan && vulkanGlslc != null)
                    args += "-DVulkan_GLSLC_EXECUTABLE=$vulkanGlslc"
                if (enableVulkan && vulkanIncludeDir != null)
                    args += "-DVulkan_INCLUDE_DIR=$vulkanIncludeDir"
                arguments += args
                cppFlags += listOf("-std=c++17", "-fexceptions", "-frtti")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        create("release") {
            if (useReleaseSigning) {
                storeFile = file(ksPath!!)
                storePassword = ksPassword
                keyAlias = ksAlias
                keyPassword = ksKeyPassword
            }
        }
    }

    buildTypes {
        debug { isMinifyEnabled = false }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (useReleaseSigning) "release" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { viewBinding = true; buildConfig = true }
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
