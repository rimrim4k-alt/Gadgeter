plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "top.wsdx233.gadgeter"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "top.wsdx233.gadgeter"
        minSdk = 26
        targetSdk = 36
        versionCode = (project.findProperty("appVersionCode") as? String)?.toIntOrNull() ?: 20260301
        versionName = (project.findProperty("appVersionName") as? String)?.takeIf { it.isNotBlank() } ?: "0.1.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/INDEX.LIST"
            )
            pickFirsts += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    
    // BouncyCastle 签名
    implementation("org.bouncycastle:bcprov-jdk15on:1.70")
    implementation("org.bouncycastle:bcpkix-jdk15on:1.70")

    // smali/baksmali（DEX 操作）
    implementation("com.android.tools.smali:smali:3.0.3")
    implementation("com.android.tools.smali:smali-baksmali:3.0.3")
    
    // 解析 AXML manifest
    implementation("net.dongliu:apk-parser:2.6.10")
    
    // 协程（后台处理）
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    
    // Navigation Compose
    implementation("androidx.navigation:navigation-compose:2.8.5")
    
    // ViewModel Compose
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    
    // apksig (v2/v3 signing)
    implementation("com.android.tools.build:apksig:8.3.0")
    
    // XZ Decoder
    implementation("org.tukaani:xz:1.9")
    implementation(libs.androidx.media3.exoplayer)

    // Optional Shizuku privileged bridge (100% optional at runtime)
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    // REAndroid ARSCLib (aapt2-free binary resources.arsc & AXML engine)
    implementation("io.github.reandroid:ARSCLib:1.4.0")

    // Sora Code Editor (high-performance native IDE viewer for decoded XML / Smali)
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("io.github.rosemoe:editor-bom:0.24.0"))
    implementation("io.github.rosemoe:editor")

    // JELF (pure-JVM ELF/.so binary parser for native diagnostics & 16KB page alignment)
    implementation("net.fornwall:jelf:0.12.0")

    // Android R8 / D8 (official Google DEX compiler, merger & optimizer)
    implementation("com.android.tools:r8:8.7.18")

    // Bundletool (official Google AAB / Split APK engine; requires minSdk 26+)
    implementation("com.android.tools.build:bundletool:1.18.3") {
        exclude(group = "com.google.guava", module = "listenablefuture")
    }

    // JADX Core + DEX input plugin (on-device Java decompiler; requires minSdk 26+)
    implementation("io.github.skylot:jadx-core:1.5.6")
    implementation("io.github.skylot:jadx-dex-input:1.5.6")

    // Stage 4: Background indexing & enterprise archive engine
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.apache.commons:commons-compress:1.28.0")

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}