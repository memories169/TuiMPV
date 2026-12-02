import com.android.build.api.variant.FilterConfiguration
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose.compiler)
  alias(libs.plugins.kotlinx.serialization)
  alias(libs.plugins.ksp)
  alias(libs.plugins.room)
  alias(libs.plugins.aboutlibraries)
}

android {
  namespace = "dev.tuimpv.tuimpv"
  compileSdk = 37

  externalNativeBuild {
    // libytdl.so is compiled from app/src/main/cpp/libytdl.c with the NDK.
    ndkBuild {
      path("src/main/cpp/Android.mk")
    }
  }

  defaultConfig {
    applicationId = "dev.tuimpv.tuimpv"
    minSdk = 26
    targetSdk = 36
    versionCode = 131
    versionName = "1.3.1"

    vectorDrawables {
      useSupportLibrary = true
    }

    buildConfigField("String", "GIT_SHA", "\"${getCommitSha()}\"")
    buildConfigField("int", "GIT_COUNT", getCommitCount())
  }

  // Single distribution: standard build for arm64-v8a devices only (TuiMPV + bundled
  // yt-dlp/Python runtime are arm64-only by design).
  flavorDimensions += "distribution"
  productFlavors {
    create("standard") {
      dimension = "distribution"
      isDefault = true
      buildConfigField("boolean", "ENABLE_UPDATE_FEATURE", "true")
      buildConfigField("boolean", "SCOPED_STORAGE_ONLY", "false")
      ndk {
        abiFilters += "arm64-v8a"
      }
    }
  }

  // Bundles the embedded CPython + yt-dlp runtime into jniLibs/assets at configuration
  // time (CI has network; gradle task cache keeps it cheap).
  val prepareYtdlRuntime = tasks.register("prepareYtdlRuntime") {
    val outJni = layout.buildDirectory.dir("ytdl-runtime/jniLibs/arm64-v8a")
    val outAssets = layout.buildDirectory.dir("ytdl-runtime/assets")
    outputs.dir(outJni)
    outputs.dir(outAssets)
    doLast {
      val jniDir = outJni.get().asFile.apply { mkdirs() }
      val assetsDir = outAssets.get().asFile.apply { mkdirs() }
      val tmp = layout.buildDirectory.dir("ytdl-runtime/tmp").get().asFile.apply { mkdirs() }

      // curl is always present on CI runners; avoids kotlin-dsl import restrictions.
      fun fetch(url: String, dest: File) {
        if (dest.exists() && dest.length() > 0) return
        val rc = ProcessBuilder("curl", "-fsSL", "--retry", "3", "-o", dest.absolutePath, url)
          .inheritIO().start().waitFor()
        if (rc != 0) throw GradleException("download failed (rc=$rc): $url")
      }

      // 1) Chaquopy prebuilt CPython 3.13.9 (arm64-v8a) + stdlib .pyc tree.
      val arm64Zip = File(tmp, "chaquopy-arm64.zip")
      fetch("https://repo1.maven.org/maven2/com/chaquo/python/target/3.13.9-0/target-3.13.9-0-arm64-v8a.zip", arm64Zip)
      val stdlibZip = File(tmp, "chaquopy-stdlib.zip")
      fetch("https://repo1.maven.org/maven2/com/chaquo/python/target/3.13.9-0/target-3.13.9-0-stdlib-pyc.zip", stdlibZip)

      // libpython3.13.so -> libpython.so (loaded by libytdl.so via dlopen).
      ZipFile(arm64Zip).use { z ->
        z.getInputStream(z.getEntry("jniLibs/arm64-v8a/libpython3.13.so")).use { input ->
          File(jniDir, "libpython.so").outputStream().use { input.copyTo(it) }
        }
        z.getInputStream(z.getEntry("jniLibs/arm64-v8a/libssl_python.so")).use { input ->
          File(jniDir, "libssl_python.so").outputStream().use { input.copyTo(it) }
        }
        z.getInputStream(z.getEntry("jniLibs/arm64-v8a/libcrypto_python.so")).use { input ->
          File(jniDir, "libcrypto_python.so").outputStream().use { input.copyTo(it) }
        }
        // lib-dynload extension modules next to the stdlib.
        val dynloadDir = File(assetsDir, "lib-dynload").apply { mkdirs() }
        val dynEntries = z.entries()
        while (dynEntries.hasMoreElements()) {
          val e = dynEntries.nextElement()
          if (e.isDirectory || !e.name.startsWith("lib-dynload/arm64-v8a/")) continue
          File(dynloadDir, File(e.name).name).outputStream().use { out ->
            z.getInputStream(e).use { it.copyTo(out) }
          }
        }
      }

      // 2) Stdlib as python313.zip (zipimport-friendly, exactly what PYTHONPATH expects).
      ZipOutputStream(File(assetsDir, "python313.zip").outputStream()).use { out ->
        ZipFile(stdlibZip).use { z ->
          val entries = z.entries()
          while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (e.isDirectory) continue
            out.putNextEntry(ZipEntry(e.name))
            z.getInputStream(e).use { it.copyTo(out) }
            out.closeEntry()
          }
        }
      }

      // 3) yt-dlp zipimport script as an asset (installed to filesDir on first run).
      val ytdlpScript = File(tmp, "yt-dlp")
      fetch("https://github.com/yt-dlp/yt-dlp/releases/download/2026.11.23/yt-dlp", ytdlpScript)
      ytdlpScript.copyTo(File(assetsDir, "ytdlp.zip"), overwrite = true)
    }
  }

  // AGP's ndkBuild merge skips BUILD_EXECUTABLE outputs — copy the ELF exec (libytdl.so)
  // into our generated jniLibs dir so packaging picks it up from the sourceSet dir.
  val exportYtdlExecutable = tasks.register("exportYtdlExecutable") {
    val ndkOut = layout.buildDirectory.dir("intermediates/cxx/Debug") // placeholder; resolve at exec
    val outJni = layout.buildDirectory.dir("ytdl-runtime/jniLibs/arm64-v8a")
    outputs.file(outJni.map { it.file("libytdl.so") })
    doLast {
      val jniDir = outJni.get().asFile.apply { mkdirs() }
      // The exec lands under obj/local/<abi>/ in ndk-build layouts, or under
      // intermediates/cxx/<variant>/obj/arm64-v8a for AGP's ndkBuild integration.
      val roots = listOf(
        layout.buildDirectory.dir("intermediates/cxx").get().asFile,
        File(layout.buildDirectory.get().asFile, "obj"),
      )
      val found = sequence {
        roots.forEach { root ->
          if (root.exists()) {
            root.walkTopDown()
              .filter { it.isFile && it.name == "libytdl.so" && it.absolutePath.contains("arm64") }
              .forEach { yield(it) }
          }
        }
      }.firstOrNull() ?: throw GradleException("libytdl.so executable output not found after ndkBuild")
      found.copyTo(File(jniDir, "libytdl.so"), overwrite = true)
      found.setExecutable(true)
      logger.lifecycle("exported libytdl.so exec from ${'$'}{found.path}")
    }
  }
  tasks.matching { it.name.startsWith("mergeStandard") || it.name.startsWith("packageStandard") }
    .configureEach { dependsOn(exportYtdlExecutable) }
  // Ordering: export copies the exec only AFTER ndkBuild produced it.
  val ndkBuildTasks = project.tasks.matching { it.name.startsWith("buildNdkBuild") }
  exportYtdlExecutable.configureEach { task -> task.mustRunAfter(ndkBuildTasks) }

  // Generated yt-dlp runtime feeds the standard variant: jniLibs + assets source dirs
  // point into build/ytdl-runtime; the packaging task runs before any native/asset merge.
  sourceSets["main"].apply {
    // AGP 9 non-deprecated dirs API: append generated runtime dirs.
    jniLibs.directories.add(layout.buildDirectory.dir("ytdl-runtime/jniLibs").get().asFile.absolutePath)
    assets.directories.add(layout.buildDirectory.dir("ytdl-runtime/assets").get().asFile.absolutePath)
  }
  tasks.matching {
    it.name.startsWith("externalNativeBuild") ||
      it.name.startsWith("mergeStandard") ||
      it.name.startsWith("packageStandard")
  }.configureEach {
    dependsOn(prepareYtdlRuntime)
  }

  dependenciesInfo {
    includeInApk = false
    includeInBundle = false
  }

  splits {
    abi {
      isEnable = true
      reset()
      include("arm64-v8a")
      isUniversalApk = true
    }
  }

  buildTypes {
    named("release") {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro"
      )
      ndk {
        debugSymbolLevel = "none"
      }
      // CI signing: when the ANDROID_SIGNING_KEY_BASE64 secret exists the keystore is
      // restored to app/keystore/tuimpv-release.p12 and these env vars are set.
      val ksFile = System.getenv("KEYSTORE_FILE")
      val ksPass = System.getenv("KEYSTORE_PASSWORD")
      val keyAlias = System.getenv("KEY_ALIAS")
      val keyPass = System.getenv("KEY_PASSWORD")
      val keystoreFile = ksFile?.let { rootProject.files(it).singleFile }
      if (keystoreFile != null && ksPass != null && keyAlias != null && keyPass != null &&
        keystoreFile.exists()
      ) {
        val releaseSigning = signingConfigs.create("release")
        releaseSigning.storeFile = keystoreFile
        releaseSigning.storePassword = ksPass
        releaseSigning.keyAlias = keyAlias
        releaseSigning.keyPassword = keyPass
        signingConfig = releaseSigning
      }
    }

    create("preview") {
      initWith(getByName("release"))
      signingConfig = null
      applicationIdSuffix = ".preview"
      versionNameSuffix = "-${getCommitCount()}"
    }

    named("debug") {
      applicationIdSuffix = ".debug"
      versionNameSuffix = "-${getCommitCount()}"
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    viewBinding = true
    buildConfig = true
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
      excludes += "META-INF/DEPENDENCIES"
      excludes += "META-INF/LICENSE*"
      excludes += "META-INF/NOTICE*"
      excludes += "META-INF/*.kotlin_module"
      excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    }
    jniLibs {
      useLegacyPackaging = true
    }
  }

  @Suppress("UnstableApiUsage")
  androidResources {
    generateLocaleConfig = true
  }
}

androidComponents {
  onVariants { variant ->
    if (variant.name == "standard") {
      variant.packaging.jniLibs.pickFirsts.add("**/libpython.so")
    }
  }

  val abiCodes = mapOf(
    "arm64-v8a" to 2
  )

  onVariants { variant ->
    variant.outputs.forEach { output ->
      val abi = output.filters
        .find { it.filterType == FilterConfiguration.FilterType.ABI }
        ?.identifier

      output.versionCode.set(
        (output.versionCode.orNull ?: 0) * 10 + (abiCodes[abi] ?: 0)
      )
    }
  }
}

kotlin {
  compilerOptions {
    freeCompilerArgs.addAll(
      "-Xcontext-parameters",
      "-Xannotation-default-target=param-property",
      "-opt-in=com.google.accompanist.permissions.ExperimentalPermissionsApi",
      "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api"
    )
    jvmTarget.set(JvmTarget.JVM_17)
  }
}

composeCompiler {
  includeSourceInformation = true
}

room {
  schemaDirectory("$projectDir/schemas")
}

dependencies {
  implementation(libs.androidx.activity.compose)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.ui)
  implementation(libs.androidx.ui.graphics)
  implementation(libs.androidx.material3.android)
  implementation("com.google.android.material:material:1.13.0")
  implementation(libs.androidx.compose.material)
  implementation(libs.androidx.ui.tooling.preview)
  debugImplementation(libs.androidx.ui.tooling)
  implementation(libs.bundles.compose.navigation3)
  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.compose.constraintlayout)
  implementation("androidx.preference:preference-ktx:1.2.1")
  implementation("androidx.constraintlayout:constraintlayout:2.2.0")
  implementation(libs.androidx.material3.icons.extended)
  implementation(libs.androidx.compose.animation.graphics)
  implementation(libs.mediasession)
  implementation(libs.androidx.documentfile)
  implementation(libs.saveable)

  implementation(platform(libs.koin.bom))
  implementation(libs.bundles.koin)

  implementation(libs.seeker)
  implementation(libs.compose.prefs)
  implementation(libs.aboutlibraries.compose.m3)

  implementation(libs.accompanist.permissions)

  implementation(libs.room.runtime)
  ksp(libs.room.compiler)
  implementation(libs.room.ktx)

  implementation(libs.kotlinx.immutable.collections)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.okhttp)

  implementation(libs.truetype.parser)
  implementation(libs.fsaf)
  implementation(libs.mediainfo.lib)
  implementation(libs.mpv.android)

  // Network protocol libraries
  implementation(libs.smbj)
  implementation(libs.commons.net)
  implementation(libs.sardine.android) {
    exclude(group = "xpp3", module = "xpp3")
  }
  implementation(libs.nanohttpd)
  implementation(libs.lazycolumnscrollbar)
  implementation(libs.reorderable)
}

/* ---------------- Git helpers ---------------- */

fun getCommitCount(): String =
  runCommand("git rev-list --count HEAD") ?: "0"

fun getCommitSha(): String =
  runCommand("git rev-parse --short HEAD") ?: "unknown"

fun runCommand(command: String): String? =
  try {
    val parts = command.split(' ')
    val process = ProcessBuilder(parts)
      .redirectErrorStream(true)
      .start()

    val output = process.inputStream
      .bufferedReader()
      .readText()
      .trim()

    process.waitFor()
    output.ifEmpty { null }
  } catch (e: Exception) {
    null
  }
