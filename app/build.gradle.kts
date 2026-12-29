import java.util.Properties
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localSigning = Properties().apply {
    rootProject.file("signing.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signingValue(key: String) = providers.environmentVariable(key).orNull ?: localSigning.getProperty(key)
val releaseKeystorePath = signingValue("HYPERBG_KEYSTORE_PATH")
val releaseKeystorePassword = signingValue("HYPERBG_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingValue("HYPERBG_KEY_ALIAS")
val releaseKeyPassword = signingValue("HYPERBG_KEY_PASSWORD")
val releaseSigningReady = listOf(
    releaseKeystorePath,
    releaseKeystorePassword,
    releaseKeyAlias,
    releaseKeyPassword,
).all { !it.isNullOrBlank() }
val releaseRequested = gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }

if (releaseRequested && !releaseSigningReady) {
    error("Release builds require the private HYPERBG signing environment variables")
}

android {
    namespace = "com.ciallo.hyperbackground"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.ciallo.hyperbackground"
        minSdk = 33
        targetSdk = 37
        versionCode = 2026122903
        versionName = "2.0.3"

        // Keep the runtime/UI preset exclusion tied to the actual LSPosed scope manifest.
        val declaredScopes = providers.fileContents(layout.projectDirectory.file("src/main/resources/META-INF/xposed/scope.list"))
            .asText.get().lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .distinct().joinToString(",")
        buildConfigField("String", "DECLARED_SCOPE_PACKAGES", "\"$declaredScopes\"")

    }

    androidResources { localeFilters += listOf("en", "zh-rCN") }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = file(requireNotNull(releaseKeystorePath))
                storePassword = requireNotNull(releaseKeystorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        create("releaseFast") {
            initWith(getByName("release"))
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    lint {
        // Match HyperIsland. AGP 9.5.3's release lint crashes in FIR on the Compose shell.
        checkReleaseBuilds = false
    }

    packaging {
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

// 构建前把仓库根目录的 CHANGELOG.md 同步进 assets，作为“本次版本说明”卡片的唯一数据源。
// 直接写入默认 assets 源集目录，避免向 Android SourceSet 传入 Provider。
val syncChangelogAsset by tasks.registering(Copy::class) {
    from(rootProject.file("CHANGELOG.md"))
    into(layout.projectDirectory.dir("src/main/assets"))
}

tasks.named("preBuild") {
    dependsOn(syncChangelogAsset)
}

dependencies {
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("org.jetbrains.compose.foundation:foundation-android:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.core:core-ktx:1.19.0")

    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:0.9.5-rc06")

    implementation("org.luckypray:dexkit:2.3.1")

    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("org.json:json:20261213")
    testImplementation("junit:junit:4.13.2")
    testImplementation("io.github.libxposed:api:102.0.0")
}
