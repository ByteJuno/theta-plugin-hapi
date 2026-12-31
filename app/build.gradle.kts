import groovy.json.JsonOutput

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

private val sharedGroups = listOf(
    "androidx.collection",
    "androidx.compose.animation",
    "androidx.compose.foundation",
    "androidx.compose.material",
    "androidx.compose.material3",
    "androidx.compose.runtime",
    "androidx.compose.ui",
    "androidx.lifecycle",
    "androidx.savedstate",
    "io.github.bytejuno.theta",
)

private val sharedModules = listOf(
    "org.jetbrains.kotlin" to "kotlin-stdlib",
    "org.jetbrains.kotlin" to "kotlin-stdlib-common",
    "org.jetbrains.kotlin" to "kotlin-stdlib-jdk7",
    "org.jetbrains.kotlin" to "kotlin-stdlib-jdk8",
    "org.jetbrains.kotlinx" to "kotlinx-coroutines-android",
    "org.jetbrains.kotlinx" to "kotlinx-coroutines-bom",
    "org.jetbrains.kotlinx" to "kotlinx-coroutines-core",
    "org.jetbrains.kotlinx" to "kotlinx-coroutines-core-jvm",
    "org.jetbrains.kotlinx" to "kotlinx-serialization-bom",
    "org.jetbrains.kotlinx" to "kotlinx-serialization-core",
    "org.jetbrains.kotlinx" to "kotlinx-serialization-core-jvm",
    "org.jetbrains.kotlinx" to "kotlinx-serialization-json",
    "org.jetbrains.kotlinx" to "kotlinx-serialization-json-jvm",
)

abstract class GenerateHapiThetaManifest : DefaultTask() {
    @get:Input abstract val pluginId: Property<String>
    @get:Input abstract val pluginName: Property<String>
    @get:Input abstract val pluginSummary: Property<String>
    @get:Input abstract val pluginLocales: MapProperty<String, Map<String, String>>
    @get:Input abstract val pluginVersion: Property<String>
    @get:Input abstract val pluginVersionCode: Property<Int>
    @get:Input abstract val apiLevel: Property<Int>
    @get:Input abstract val entry: Property<String>
    @get:Input abstract val provides: ListProperty<String>
    @get:Input abstract val declares: ListProperty<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val manifest = linkedMapOf(
            "schema" to 1,
            "id" to pluginId.get(),
            "name" to pluginName.get(),
            "summary" to pluginSummary.get(),
            "locales" to pluginLocales.get(),
            "version" to pluginVersion.get(),
            "versionCode" to pluginVersionCode.get(),
            "type" to "dex",
            "apiLevel" to apiLevel.get(),
            "entry" to entry.get(),
            "provides" to provides.get(),
            "declares" to declares.get(),
            "requires" to linkedMapOf("root" to false, "lsposed" to false),
            "hooks" to emptyList<Any>(),
        )
        val json = JsonOutput.prettyPrint(JsonOutput.toJson(manifest))
        outputDir.file("theta-plugin.json").get().asFile.writeText(json + "\n", Charsets.UTF_8)
    }
}

val releaseStoreFile = providers.environmentVariable("HAPI_RELEASE_STORE_FILE").orNull
val releaseStorePassword = providers.environmentVariable("HAPI_RELEASE_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("HAPI_RELEASE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("HAPI_RELEASE_KEY_PASSWORD").orNull

android {
    namespace = "io.github.bytejuno.theta.plugin.hapi"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.bytejuno.theta.plugin.hapi"
        minSdk = 33
        targetSdk = 37
        versionCode = 11
        versionName = "0.8.0"
    }

    signingConfigs {
        if (!releaseStoreFile.isNullOrBlank()) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

androidComponents {
    onVariants { variant ->
        sharedGroups.forEach { group ->
            variant.runtimeConfiguration.exclude(mapOf("group" to group))
        }
        sharedModules.forEach { (group, module) ->
            variant.runtimeConfiguration.exclude(mapOf("group" to group, "module" to module))
        }

        val output = variant.outputs.single()
        val taskName = "generate${variant.name.replaceFirstChar(Char::uppercase)}ThetaManifest"
        val task = tasks.register<GenerateHapiThetaManifest>(taskName) {
            pluginId.set("io.github.bytejuno.theta.plugin.hapi")
            pluginName.set("HAPI")
            pluginSummary.set(
                "Bridge remote HAPI coding-agent hubs (Claude Code, Codex, Agy, Gemini) into Theta with official-app-parity UX: real-time SSE streaming, interactive tool details & inline diffs, Git Changes & file browser, session config, scratchlist, scheduled send, question approvals, and 9 AI tools.",
            )
            pluginLocales.set(
                linkedMapOf(
                    "zh" to linkedMapOf(
                        "name" to "HAPI 远程开发助手",
                        "summary" to "将远程 HAPI 编程代理中枢（Claude Code、Codex、Agy、Gemini）深度接入 Theta：SSE 实时流、工具详情与内联 Diff、Git 变更与文件浏览器、会话配置、草稿箱、定时发送、交互式提问审批及 9 项 AI 工具。",
                    ),
                    "en" to linkedMapOf(
                        "name" to "HAPI Remote Dev Assistant",
                        "summary" to "Bridge remote HAPI coding-agent hubs (Claude Code, Codex, Agy, Gemini) into Theta with official-app-parity UX: real-time SSE streaming, interactive tool details & inline diffs, Git Changes & file browser, session config, scratchlist, scheduled send, question approvals, and 9 AI tools.",
                    ),
                ),
            )
            pluginVersion.set(output.versionName.map { requireNotNull(it) })
            pluginVersionCode.set(output.versionCode.map { requireNotNull(it) })
            apiLevel.set(2)
            entry.set("io.github.bytejuno.theta.plugin.hapi.HapiPlugin")
            provides.set(listOf("tool", "settings"))
            declares.set(listOf("network"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(task, GenerateHapiThetaManifest::outputDir)
    }
}

dependencies {
    // Provided by Theta host at runtime; never bundle into plugin APK.
    compileOnly("io.github.bytejuno.theta:theta-sdk:0.1.0-SNAPSHOT")
    compileOnly(platform("androidx.compose:compose-bom:2026.09.00"))
    compileOnly("androidx.compose.material3:material3")
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.12.0")

    // Unit test classpath runs in JVM outside Theta host.
    testImplementation("junit:junit:4.13.2")
    testImplementation("io.github.bytejuno.theta:theta-sdk:0.1.0-SNAPSHOT")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.12.0")
}
