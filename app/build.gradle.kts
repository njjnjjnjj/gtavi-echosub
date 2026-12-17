import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.gtaviradio.subtitles"
    compileSdk = 34
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.gtaviradio.subtitles"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "1.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++20", "-O3", "-fno-math-errno")
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    flavorDimensions += "device"
    productFlavors {
        create("phone") { dimension = "device" }
        create("tv") {
            dimension = "device"
            isDefault = true
            applicationId = "io.github.njjnjjnjj.echosub.tv"
        }
    }

    val keystorePropsFile = listOf(
        rootProject.file("keystore.properties"),
        file("keystore.properties")
    ).firstOrNull { it.isFile }
    val keystoreProps = Properties().apply {
        if (keystorePropsFile != null) {
            keystorePropsFile.inputStream().use { load(it) }
        }
    }
    val releaseStorePath = keystoreProps.getProperty("storeFile") ?: System.getenv("ECHOSUB_STORE_FILE")
    val releaseStoreFile = releaseStorePath?.let { path ->
        val candidate = file(path)
        if (candidate.isFile) candidate else rootProject.file(path).takeIf { it.isFile }
    }
    val releaseStorePassword = keystoreProps.getProperty("storePassword") ?: System.getenv("ECHOSUB_STORE_PASSWORD")
    val releaseKeyAlias = keystoreProps.getProperty("keyAlias") ?: System.getenv("ECHOSUB_KEY_ALIAS")
    val releaseKeyPassword = keystoreProps.getProperty("keyPassword") ?: System.getenv("ECHOSUB_KEY_PASSWORD")
    val hasReleaseSigning = releaseStoreFile != null &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        create("echosub") {
            val ks = file("echosub-debug.jks")
            if (ks.isFile) {
                storeFile = ks
                storePassword = "echosub123"
                keyAlias = "echosub"
                keyPassword = "echosub123"
            }
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val ks = file("echosub-debug.jks")
            signingConfig = when {
                hasReleaseSigning -> signingConfigs.getByName("release")
                ks.isFile -> signingConfigs.getByName("echosub")
                else -> signingConfigs.getByName("debug")
            }
        }
        debug {
            isMinifyEnabled = false
            val ks = file("echosub-debug.jks")
            if (ks.isFile) signingConfig = signingConfigs.getByName("echosub")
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
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.10"
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            val sdkDir = listOfNotNull(
                run {
                    val propsFile = rootProject.file("local.properties")
                    if (propsFile.isFile) {
                        propsFile.readLines()
                            .firstOrNull { it.startsWith("sdk.dir=") }
                            ?.substringAfter("sdk.dir=")
                            ?.replace("\\:", ":")
                            ?.replace("\\\\", "\\")
                    } else null
                },
                System.getenv("ANDROID_HOME"),
                System.getenv("ANDROID_SDK_ROOT")
            ).map(::file).firstOrNull { it.isDirectory }
            val minCmake = listOf(3, 22, 1)
            val availableCmake = sdkDir?.resolve("cmake")?.listFiles()
                ?.filter { it.isDirectory && it.resolve("bin").isDirectory }
                ?.mapNotNull { dir ->
                    val parts = dir.name.split('.').mapNotNull { it.toIntOrNull() }
                    if (parts.size >= 3) dir.name to parts.take(3) else null
                }
                ?.filter { (_, v) ->
                    v[0] > minCmake[0] ||
                        (v[0] == minCmake[0] && (v[1] > minCmake[1] || (v[1] == minCmake[1] && v[2] >= minCmake[2])))
                }
                ?.maxWithOrNull(compareBy({ it.second[0] }, { it.second[1] }, { it.second[2] }))
                ?.first
            if (availableCmake != null) {
                version = availableCmake
            }
        }
    }
    androidResources {
        noCompress += listOf("bin", "sqlite")
    }
    sourceSets {
        getByName("main") {
            assets.srcDirs("src/main/assets", "../resources/apk_assets")
        }
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    add("tvImplementation", "androidx.core:core-splashscreen:1.0.1")
    add("tvImplementation", "com.google.zxing:core:3.5.3")
    add("tvImplementation", "dev.mobile:dadb:1.2.9") {
        exclude(group = "org.graalvm.buildtools", module = "junit-platform-native")
    }
    val composeBom = platform("androidx.compose:compose-bom:2024.02.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.datastore:datastore-preferences:1.0.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:core:1.5.0")
    androidTestImplementation("androidx.test:runner:1.5.2")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
}

val syncBasePacks by tasks.registering {
    doLast {
        val packsRoot = rootProject.file("resources/apk_assets/packs")
        val requiredPacks = listOf("radio", "music", "npc")
        val requiredFiles = listOf("fp_index.bin", "subtitles.sqlite", "manifest.json")
        val ready = requiredPacks.all { pack ->
            requiredFiles.all { f ->
                val target = file("$packsRoot/$pack/$f")
                target.exists() && target.length() > 0L
            }
        }
        if (ready) return@doLast
        if (project.findProperty("skipSyncPacks")?.toString()?.toBoolean() == true) {
            logger.warn("skipSyncPacks=true: skipping automatic base pack sync.")
            return@doLast
        }
        val script = rootProject.file("tools/sync_upstream_packs.py")
        val home = System.getProperty("user.home")
        val candidates = mutableListOf<String>()
        project.findProperty("pythonExe")?.toString()?.let { candidates += it }
        System.getenv("PYTHON_EXE")?.let { candidates += it }
        candidates += listOf("python", "python3", "py")
        listOf(
            file("$home/.conda/envs"),
            file("$home/miniconda3/envs"),
            file("$home/anaconda3/envs"),
            file("$home/AppData/Local/Programs/Python")
        ).filter { it.isDirectory }.forEach { dir ->
            dir.listFiles()?.forEach { child ->
                candidates += file("${child.absolutePath}/python.exe").absolutePath
            }
        }
        candidates += listOf(
            "$home/miniconda3/python.exe",
            "$home/anaconda3/python.exe",
            "C:/ProgramData/miniconda3/python.exe",
            "C:/ProgramData/anaconda3/python.exe"
        )
        val pythonCmd = candidates.firstOrNull { cmd ->
            if (cmd.contains("WindowsApps", ignoreCase = true)) return@firstOrNull false
            runCatching {
                val p = ProcessBuilder(cmd, "-c", "import sys; assert sys.version_info >= (3, 9)")
                    .redirectErrorStream(true)
                    .start()
                p.waitFor() == 0
            }.getOrDefault(false)
        } ?: throw GradleException(
            "Python 3 is required to run tools/sync_upstream_packs.py (set PYTHON_EXE or -PpythonExe=<path>)"
        )
        logger.lifecycle("Base packs missing; running ${script.name} to download and convert upstream packs...")
        val proc = ProcessBuilder(pythonCmd, script.absolutePath)
            .directory(rootProject.projectDir)
            .inheritIO()
            .start()
        val exit = proc.waitFor()
        if (exit != 0) {
            throw GradleException(
                "sync_upstream_packs.py failed (exit=$exit). " +
                    "You can run it manually with --source-dir <GameSub目录> or pass -PskipSyncPacks=true for offline debug builds."
            )
        }
    }
}

val checkExternalPacks by tasks.registering {
    dependsOn(syncBasePacks)
    doLast {
        if (project.findProperty("skipSyncPacks")?.toString()?.toBoolean() == true) {
            return@doLast
        }
        val packsRoot = rootProject.file("resources/apk_assets/packs")
        val requiredPacks = listOf("radio", "music", "npc")
        val requiredFiles = listOf("fp_index.bin", "subtitles.sqlite", "manifest.json")
        val missing = mutableListOf<String>()
        for (pack in requiredPacks) {
            for (f in requiredFiles) {
                val target = file("$packsRoot/$pack/$f")
                if (!target.exists() || target.length() == 0L) {
                    missing += "resources/apk_assets/packs/$pack/$f"
                }
            }
        }
        if (missing.isNotEmpty()) {
            throw GradleException(
                buildString {
                    appendLine()
                    appendLine("======================================================================")
                    appendLine(" 缺少构建所需的外部资源包文件 (Missing external pack assets):")
                    missing.take(6).forEach { appendLine("   - $it") }
                    if (missing.size > 6) appendLine("   ... 共缺少 ${missing.size} 个文件")
                    appendLine()
                    appendLine(" 请运行 python tools/sync_upstream_packs.py 自动下载并转换上游基础包，")
                    appendLine(" 或通过 --source-dir <GameSub目录> 指定本地上游目录。")
                    appendLine("======================================================================")
                }
            )
        }
    }
}

tasks.configureEach {
    if (name == "prePhoneDebugBuild" || name == "prePhoneReleaseBuild" || name == "preTvReleaseBuild" || name == "preTvDebugBuild") {
        dependsOn(checkExternalPacks)
    }
}
