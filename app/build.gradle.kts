plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Branch dispenser-satu-tablet: its own package, so it installs NEXT TO the original app
// (id.esgas.kotakobat) on the same tablet instead of replacing it. Its data is separate.
val idAplikasi = "id.esgas.kotakobat.satutablet"

// Firebase Cloud Messaging is optional: the Google Services plugin (which reads
// app/google-services.json, kept out of git) is applied only when that file exists and has a
// client for this package. Without it the app builds and caregivers get alerts over the relay's
// live stream (SSE).
val googleServices = file("google-services.json")
if (googleServices.exists() && googleServices.readText().contains("\"$idAplikasi\"")) {
    apply(plugin = "com.google.gms.google-services")
} else {
    logger.warn("app/google-services.json missing or without $idAplikasi: building without Firebase push.")
}

android {
    namespace = "com.fallbracelet"
    compileSdk = 37

    defaultConfig {
        applicationId = idAplikasi
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        // One fixed debug key for every build (CI included), so a new test APK installs over the
        // old one and keeps its data. Same idea as Android's own debug key: not a secret, debug only.
        getByName("debug") {
            storeFile = file("kotakobat-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.activity.compose)
    implementation(libs.webkit)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.service)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.datastore.preferences)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.play.services)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}

// The virtual dispenser page and its 3D assets live once, in relay/web/ (the relay serves them to a
// second device). The APK gets a copy under assets/dispenser/ for DispenserLokalActivity.
abstract class SalinHalamanDispenser : DefaultTask() {
    @get:InputDirectory
    abstract val sumber: DirectoryProperty

    @get:OutputDirectory
    abstract val keluaran: DirectoryProperty

    @get:javax.inject.Inject
    abstract val berkas: FileSystemOperations

    @TaskAction
    fun salin() {
        berkas.sync {
            from(sumber) {
                include("dispenser.html", "aset/**")
                into("dispenser")
            }
            into(keluaran)
        }
    }
}

val salinDispenser = tasks.register<SalinHalamanDispenser>("salinHalamanDispenser") {
    sumber.set(rootProject.layout.projectDirectory.dir("relay/web"))
}
androidComponents {
    onVariants { varian ->
        varian.sources.assets?.addGeneratedSourceDirectory(salinDispenser, SalinHalamanDispenser::keluaran)
    }
}
