import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// ferry: the phone's end of ferry, folder sync through one relay. The sync
// itself is ferry's own Rust code (../../../ferry), built here as
// libferry_jni.so and run on a thread of the app's ":sync" process.

val nativeDir = project.file("native")
val nativeOut = nativeDir.resolve("target/aarch64-linux-android/release/libferry_jni.so")

val ndkHome: String? = System.getenv("ANDROID_NDK_HOME")
    ?: System.getenv("ANDROID_NDK_ROOT")
    ?: project.findProperty("android.ndkPath") as String?
    ?: File(System.getProperty("user.home"), ".android-sdk/ndk").listFiles()?.maxOrNull()?.path

fun cargoEnv(): Map<String, String> {
    val current = System.getenv()
    val out = current.toMutableMap()
    out["PATH"] = "/usr/bin:" + (current["PATH"] ?: "")
    // Panic messages name source files. Keep this machine's folders out of
    // the library, since it goes into an APK others may download.
    out["RUSTFLAGS"] = listOfNotNull(
        current["RUSTFLAGS"],
        "--remap-path-prefix=${System.getProperty("user.home")}/=",
        "--remap-path-prefix=${rootProject.projectDir.parent}/=",
    ).joinToString(" ")
    ndkHome?.let {
        out["ANDROID_NDK_HOME"] = it
        out["ANDROID_NDK_ROOT"] = it
    }
    return out
}

val cargoBuild by tasks.registering(Exec::class) {
    group = "rust"
    description = "Build libferry_jni.so for arm64-v8a with cargo-ndk."
    workingDir = nativeDir
    environment(cargoEnv())
    commandLine("cargo", "ndk", "-t", "arm64-v8a", "build", "--release")
    inputs.dir(nativeDir.resolve("src"))
    inputs.file(nativeDir.resolve("Cargo.toml"))
    inputs.dir(rootProject.file("../ferry/src"))
    // A change of flags (the path rules above) builds the library again.
    inputs.property("rustflags", cargoEnv()["RUSTFLAGS"] ?: "")
    outputs.file(nativeOut)
}

val jniLibsOutputDir = layout.projectDirectory.dir("src/main/jniLibs")

val copyJniLibs by tasks.registering(Copy::class) {
    group = "rust"
    dependsOn(cargoBuild)
    from(nativeOut) { into("arm64-v8a") }
    into(jniLibsOutputDir)
}

tasks.named("preBuild").configure { dependsOn(copyJniLibs) }

val keyProps = Properties().apply {
    val f = project.file("key.properties")
    if (f.exists()) load(f.inputStream())
}

android {
    namespace = "com.isene.ferry"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.isene.ferry"
        minSdk = 33
        targetSdk = 35
        versionCode = 3
        versionName = "0.2.1"
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        if (keyProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(keyProps.getProperty("storeFile"))
                storePassword = keyProps.getProperty("storePassword")
                keyAlias = keyProps.getProperty("keyAlias")
                keyPassword = keyProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
    sourceSets {
        getByName("main") { jniLibs.srcDir(jniLibsOutputDir) }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.forkEvery = 1 }
    }
}

dependencies {
    // Offers a newer version at start.
    implementation(project(":update"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.material3)

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
