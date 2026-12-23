import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.dmonlab.nodefs"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.dmonlab.nodefs"
        minSdk = 26
        targetSdk = 37
        versionCode = 3
        versionName = "1.1.1"
    }

    // Optional release signing: Node FS's own key properties are kept outside the repo at
    // ~/.android-keystores/node-fs.properties (falling back to the project root for
    // local convenience). It holds storeFile, storePassword, keyAlias and keyPassword.
    // When it is absent, release builds stay unsigned (debug builds are unaffected).
    val keystorePropertiesFile = listOf(
        File(System.getProperty("user.home"), ".android-keystores/node-fs.properties"),
        rootProject.file("keystore.properties"),
    ).firstOrNull { it.exists() }
    val keystoreProperties = Properties().apply {
        keystorePropertiesFile?.let { file -> file.inputStream().use { load(it) } }
    }
    signingConfigs {
        if (keystorePropertiesFile != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (keystorePropertiesFile != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    // Keep Google's encrypted dependency metadata blob out of APKs.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/INDEX.LIST",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            )
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)

    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)

    // Native image loading (raster, GIF, WebP, SVG).
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.coil.svg)

    // Remote protocols: WebDAV (OkHttp), FTP/FTPS, SFTP, SMB, cloud via SAF.
    implementation(libs.okhttp)
    implementation(libs.commons.net)
    implementation(libs.sshj)
    implementation(libs.smbj)
    implementation(libs.bouncycastle.prov)
    implementation(libs.bouncycastle.pkix)
    implementation(libs.slf4j.nop)

    // Material You dynamic scheme variants from a wallpaper source colour.
    implementation(libs.material.color.utilities)

    // Archives: ZIP, TAR, TAR.GZ and 7z.
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.zstd.jni)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

// Copy built APKs to the host handoff folder when it is available (VM only).
// Override the base handoff directory with -PsharedApkRoot=<path> or SHARED_APK_ROOT;
// defaults to ~/shared.
val sharedApkRoot = listOf(
    providers.gradleProperty("sharedApkRoot").orNull,
    providers.environmentVariable("SHARED_APK_ROOT").orNull,
).firstOrNull { !it.isNullOrBlank() }
    ?.let { rootProject.file(it) }
    ?: File(System.getProperty("user.home"), "shared")
val sharedApkDir = File(sharedApkRoot, rootProject.projectDir.name)
listOf("Debug" to "assembleDebug", "Release" to "assembleRelease").forEach { (variant, assembleTask) ->
    val copyTask = tasks.register<Copy>("copy${variant}ApkToShared") {
        group = "distribution"
        description = "Copies the $variant APK to $sharedApkDir when the shared folder exists."
        from(layout.buildDirectory.dir("outputs/apk/${variant.lowercase()}")) {
            include("*.apk")
        }
        into(sharedApkDir)
        onlyIf { sharedApkDir.parentFile?.isDirectory == true }
    }
    tasks.matching { it.name == assembleTask }.configureEach {
        finalizedBy(copyTask)
    }
}
