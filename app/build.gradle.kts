import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")

    id("org.jetbrains.kotlin.plugin.compose")
}

fun sourceFingerprint(projectDir: File): Int {
    val roots = listOf(File(projectDir, "src/main"), File(projectDir.parentFile, "datapath"),
        File(projectDir.parentFile, "shared/src/main"))
    return roots.flatMap { root -> root.walkTopDown().filter { it.isFile &&
        it.extension in setOf("kt", "go", "aidl", "xml", "mod", "sum", "js", "txt") }.toList() }
        .sortedBy { it.relativeTo(projectDir.parentFile).path }
        .fold(7) { hash, file -> hash * 31 + file.readText().hashCode() }
}

val gomobileBind by tasks.registering(Exec::class) {
    val goModule = rootProject.layout.projectDirectory.dir("datapath")
    val outputAar = layout.buildDirectory.file("gomobile/datapath.aar")

    inputs.dir(goModule).withPropertyName("goSources")
    outputs.file(outputAar).withPropertyName("aar")

    val goBin = System.getenv("SHIZZI_GOMOBILE_HOME")?.let(::File) ?: File(System.getProperty("user.home"), "go/bin")
    val ndk = android.ndkDirectory

    workingDir = goModule.asFile
    environment("PATH", "${goBin.absolutePath}:${System.getenv("PATH")}")
    environment("ANDROID_NDK_HOME", ndk.absolutePath)
    environment("ANDROID_HOME", android.sdkDirectory.absolutePath)

    doFirst {
        val gomobile = File(goBin, "gomobile")
        check(gomobile.exists()) {
            "gomobile not found at ${gomobile.absolutePath} — " +
                "run: go install golang.org/x/mobile/cmd/gomobile@latest && gomobile init"
        }
        outputAar.get().asFile.parentFile.mkdirs()
    }

    commandLine(
        File(goBin, "gomobile").absolutePath,
        "bind",
        "-target=android/arm64",
        "-androidapi", "24",
        "-o", outputAar.get().asFile.absolutePath,
        ".",
    )
}


val embeddedShizziPlusDebugDir =
    layout.buildDirectory.dir("generated/shizziPlusAssets/debug")
val embeddedShizziPlusReleaseDir =
    layout.buildDirectory.dir("generated/shizziPlusAssets/release")
val embeddedShizziAdminDebugDir =
    layout.buildDirectory.dir("generated/shizziAdminAssets/debug")
val embeddedShizziAdminReleaseDir =
    layout.buildDirectory.dir("generated/shizziAdminAssets/release")

// A signed companion keeps its exact bytes and Android version across router updates.
// Release CI provides a directory of immutable, hash-verified APKs.
val prebuiltShizziClientDir = providers.environmentVariable("SHIZZI_PREBUILT_CLIENT_DIR")
    .orNull?.let { rootProject.file(it) }

val prepareEmbeddedShizziPlusDebug by tasks.registering(Sync::class) {
    dependsOn(":conso:assembleDebug")
    from(rootProject.layout.projectDirectory.file("conso/build/outputs/apk/debug/conso-debug.apk"))
    into(embeddedShizziPlusDebugDir.map { it.dir("shizzi") })
    rename { "Shizzi-Plus.apk" }
    outputs.dir(embeddedShizziPlusDebugDir)
}

val prepareEmbeddedShizziPlusRelease by tasks.registering(Sync::class) {
    if (prebuiltShizziClientDir == null) dependsOn(":conso:assembleRelease")
    from(prebuiltShizziClientDir?.resolve("Shizzi-conso-0.3.0-background-calls.apk")
        ?: rootProject.layout.projectDirectory.file("conso/build/outputs/apk/release/conso-release.apk").asFile)
    into(embeddedShizziPlusReleaseDir.map { it.dir("shizzi") })
    rename { "Shizzi-Plus.apk" }
    outputs.dir(embeddedShizziPlusReleaseDir)
}

val prepareEmbeddedShizziAdminDebug by tasks.registering(Sync::class) {
    dependsOn(":admin:assembleDebug")
    from(rootProject.layout.projectDirectory.file("admin/build/outputs/apk/debug/admin-debug.apk"))
    into(embeddedShizziAdminDebugDir.map { it.dir("shizzi") })
    rename { "Shizzi-Admin.apk" }
    outputs.dir(embeddedShizziAdminDebugDir)
}

val prepareEmbeddedShizziAdminRelease by tasks.registering(Sync::class) {
    if (prebuiltShizziClientDir == null) dependsOn(":admin:assembleRelease")
    from(prebuiltShizziClientDir?.resolve("Shizzi-admin-0.3.7-data-extension.apk")
        ?: rootProject.layout.projectDirectory.file("admin/build/outputs/apk/release/admin-release.apk").asFile)
    into(embeddedShizziAdminReleaseDir.map { it.dir("shizzi") })
    rename { "Shizzi-Admin.apk" }
    outputs.dir(embeddedShizziAdminReleaseDir)
}

android {
    namespace = "dev.shizzi"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.shizzi"

        minSdk = 30
        targetSdk = 35
        versionCode = 51
        versionName = "0.4.3.5.10.10.01-FREE.01"

        buildConfigField("int", "SERVICE_BUILD_ID", "${sourceFingerprint(projectDir)}")

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    val keystoreProperties = Properties().apply {
        val file = rootProject.file("keystore.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }

    signingConfigs {
        create("release") {
            val path = keystoreProperties.getProperty("storeFile")
            if (path != null) {
                storeFile = rootProject.file(path)
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    sourceSets {
        getByName("main").java.srcDir(rootProject.file("shared/src/main/java"))
        getByName("debug").assets.srcDir(embeddedShizziPlusDebugDir)
        getByName("debug").assets.srcDir(embeddedShizziAdminDebugDir)
        getByName("release").assets.srcDir(embeddedShizziPlusReleaseDir)
        getByName("release").assets.srcDir(embeddedShizziAdminReleaseDir)
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }

        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )

            if (keystoreProperties.getProperty("storeFile") != null) {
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
        aidl = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

tasks.named("preBuild") { dependsOn(gomobileBind) }

// Every Android task that consumes a variant's source sets must see the
// generated Shizzi+ asset first. Keeping the generated APK under build/
// avoids treating src/main/assets as a task output and keeps lint deterministic.
tasks.configureEach {
    when {
        name != "prepareEmbeddedShizziPlusDebug" &&
            name != "prepareEmbeddedShizziAdminDebug" &&
            name.contains("Debug", ignoreCase = true) -> {
            dependsOn(prepareEmbeddedShizziPlusDebug)
            dependsOn(prepareEmbeddedShizziAdminDebug)
        }

        name != "prepareEmbeddedShizziPlusRelease" &&
            name != "prepareEmbeddedShizziAdminRelease" &&
            name.contains("Release", ignoreCase = true) -> {
            dependsOn(prepareEmbeddedShizziPlusRelease)
            dependsOn(prepareEmbeddedShizziAdminRelease)
        }
    }
}

dependencies {

    implementation(files(layout.buildDirectory.file("gomobile/datapath.aar")))

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation("androidx.datastore:datastore-preferences:1.1.1")

    val composeBom = platform("androidx.compose:compose-bom:2025.11.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.materialkolor:material-color-utilities:2.1.1")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")

    testImplementation("junit:junit:4.13.2")

    testImplementation("org.json:json:20250107")
}
