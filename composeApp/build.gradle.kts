import com.google.devtools.ksp.gradle.KspAATask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

plugins {
	alias(libs.plugins.kotlinMultiplatform)
	alias(libs.plugins.kotlinMultiplatformLibrary)
	alias(libs.plugins.kotlin.serialization)
	alias(libs.plugins.composeMultiplatform)
	alias(libs.plugins.composeCompiler)
	alias(libs.plugins.valkyrie)
	alias(libs.plugins.ksp)
	alias(libs.plugins.androidx.room3)
}

configurations.all {
	// remove material 2
	exclude(group = "org.jetbrains.compose.material", module = "material")
	exclude(group = "androidx.compose.material", module = "material")
	// cache SNAPSHOT dependencies for less time, default 24h
	resolutionStrategy.cacheChangingModulesFor(1, "hours")
}

valkyrie {
	packageName = "app.worbus.icons"
	generateAtSync = true
	outputDirectory = layout.buildDirectory.dir("generated/sources/valkyrie")

	iconPack {
		name = "Icons"
		targetSourceSet = "commonMain"

		nested {
			name = "Brand"
			sourceFolder = "brand"
		}

		nested {
			name = "Outlined"
			sourceFolder = "outlined"
		}

		nested {
			name = "Filled"
			sourceFolder = "filled"
		}
	}
}

// Worbus P4 N2: the commit this build is made from, shown as `0.4.0 (<commit>)` (About, the crash
// report, the logs file). Read once at configuration time; the configuration cache tracks the
// command's output, so a new commit makes a new BuildInfo. "unknown" when git or the repo is absent.
val gitCommit: String = try {
	providers.exec {
		commandLine("git", "rev-parse", "--short=7", "HEAD")
		isIgnoreExitValue = true
	}.standardOutput.asText.get().trim().takeIf { Regex("[0-9a-f]{7,40}").matches(it) } ?: "unknown"
} catch (_: Exception) {
	"unknown"
}

// Worbus P5: the version name is androidApp's (one place to change it); BuildInfo carries it so the
// shared module can name it in its User-Agent (`Worbus-Android/0.10.0`).
val appVersionName: String = providers.fileContents(rootProject.layout.projectDirectory.file("androidApp/build.gradle.kts"))
	.asText.get()
	.let { Regex("""\bversionName\s*=\s*"([^"]+)"""").find(it)?.groupValues?.get(1) }
	?: error("androidApp/build.gradle.kts sets no versionName")

// B-466: this was a Sync of `resources.text.fromString(...)`. That text lives in a temp file made while the
// build is configured; when the configuration cache was reused after `build/` was deleted, the file was gone,
// the task ran as NO-SOURCE, BuildInfo.kt was never written and the compile failed. A task that writes the
// file itself in its action has nothing to lose with the cache.
val buildInfoDir = layout.buildDirectory.dir("generated/buildInfo/commonMain/kotlin")
val buildInfoFdroid: Boolean = System.getenv("FDROID") == "true" || providers.gradleProperty("fdroid")
	.map { it.toBoolean() }
	.getOrElse(false)
// Update popups (I-086): a stand-in feed for a DEBUG build's walk (`-Pworbus.updateFeed=http://127.0.0.1:4891`).
// A release build ignores it (updateFeedBase), and no workflow sets it (WorbusIdentityTest).
val buildInfoUpdateFeed: String = providers.gradleProperty("worbus.updateFeed").getOrElse("")

val generateBuildInfo = tasks.register("generateBuildInfo") {
	description = "generate BuildInfo.kt"

	val fdroid = buildInfoFdroid
	val commit = gitCommit
	val versionName = appVersionName
	val updateFeed = buildInfoUpdateFeed
	val outDir = buildInfoDir

	inputs.property("fdroid", fdroid)
	inputs.property("commit", commit)
	inputs.property("versionName", versionName)
	// Declared, or an up-to-date check serves a stale BuildInfo.kt and the stand-in build has no feed.
	inputs.property("updateFeed", updateFeed)
	outputs.dir(outDir)

	doLast {
		val file = outDir.get().asFile.resolve("app/worbus/generated/BuildInfo.kt")
		file.parentFile.mkdirs()
		file.writeText(
			"""
			|package app.worbus.generated
			|
			|object BuildInfo {
			|	const val FDROID = $fdroid
			|	const val GIT_COMMIT = "$commit"
			|	const val VERSION_NAME = "$versionName"
			|	const val UPDATE_FEED = "$updateFeed"
			|}
			|
			""".trimMargin()
		)
	}
}

tasks.withType<KotlinCompilationTask<*>>().configureEach {
	dependsOn("generateValkyrieImageVector")
	dependsOn(generateBuildInfo)
}

// no idea why ksp tasks depend on valkyrie
tasks.withType<KspAATask>().configureEach {
	dependsOn("generateValkyrieImageVector")
}

kotlin.sourceSets.commonMain {
	kotlin.srcDir(generateBuildInfo.map { buildInfoDir.get().asFile })
}

kotlin {
	android {
		namespace = "app.worbus"
		compileSdk = libs.versions.android.compileSdk.get().toInt()
		minSdk = libs.versions.android.minSdk.get().toInt()

		androidResources.enable = true

		compilerOptions {
			jvmTarget.set(JvmTarget.JVM_21)
		}

		packaging {
			resources {
				excludes += "/okhttp3/**"
				excludes += "/*.properties"
				excludes += "/org/antlr/**"
				excludes += "/com/android/tools/smali/**"
				excludes += "/org/eclipse/jgit/**"
				excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
				excludes += "/org/bouncycastle/**"
				excludes += "/META-INF/{AL2.0,LGPL2.1}"
			}
		}

		buildToolsVersion = "37.0.0"

		// JVM unit tests for commonMain's pure rule functions (commonTest), run with
		// `./gradlew :composeApp:testAndroidHostTest`. Fork-only; upstream has no tests.
		// src/androidHostTest holds the JVM-only ones, which read the source tree with java.io
		// (B-008's WashedBrowsingDriftTest); the same task runs both.
		// The resources are for the tests that open a real Compose window (B-689, AbovePagesTest).
		withHostTest { isIncludeAndroidResources = true }
	}

	sourceSets {
		commonMain.dependencies {
			implementation(libs.bundles.cmp)
			implementation(libs.bundles.ktor)
			implementation(libs.bundles.coil)
			implementation(libs.bundles.cmpThirdParty)
			implementation(libs.bundles.androidx.lifecycle)
			implementation(libs.bundles.room)
			implementation(libs.bundles.koin)

			implementation(libs.androidx.navigation3.ui)
			implementation(libs.kotlinx.datetime)
			implementation(libs.kotlinx.serialization.json)
			implementation(libs.kotlinx.collections.immutable)
			implementation(libs.androidx.datastore.preferences)
			implementation(libs.coil.gif)
			implementation(libs.haze)
			implementation(libs.haze.blur)

			implementation(libs.subsonicKotlin)
		}

		androidMain.dependencies {
			implementation(libs.bundles.ktor.android)
			implementation(libs.bundles.androidx.android)
			implementation(libs.bundles.media3)
			implementation(libs.kotlinx.coroutines.guava)
		}

		commonTest.dependencies {
			implementation(kotlin("test"))
		}

		// Fork: SongAndAlbumListSqlTest runs the list queries on a real SQLite (JVM driver).
		getByName("androidHostTest").dependencies {
			implementation(libs.sqlite.jdbc)
			// Fork (W1): PlayOrderPlayerTest drives media3's ExoPlayer itself, which needs a Looper.
			implementation(libs.robolectric)
			implementation(libs.junit4)
		}
	}

	compilerOptions {
		freeCompilerArgs.addAll("-Xexpect-actual-classes", "-Xexplicit-backing-fields")
	}
}

room3 {
	schemaDirectory("$projectDir/schemas")
}

dependencies {
	add("kspAndroid", libs.androidx.room3.compiler)

	add("kspCommonMainMetadata", libs.androidx.room3.compiler)
}
