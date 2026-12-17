plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.1.0"
    id("org.jetbrains.intellij.platform") version "2.7.1"
}

group = "org.github"
version = "1.1.1"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

// Configure IntelliJ Platform Gradle Plugin
// Read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html
dependencies {
    implementation("org.apache.commons:commons-compress:1.27.1")

    intellijPlatform {
        intellijIdeaCommunity("2025.2.2")
        plugin("com.redhat.devtools.lsp4ij:0.30.3")
        plugin("PsiViewer:252.23892.248")
        plugin("com.google.ide-perf:1.3.2")
        bundledPlugin("org.intellij.intelliLang")
        bundledPlugin("org.jetbrains.plugins.textmate")

        // Add necessary plugin dependencies for compilation here, example:
        // bundledPlugin("com.intellij.java")
    }

    testImplementation("junit:junit:4.13.2")
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "251"
        }

        changeNotes = """
            1.1.1
            <ul>
              <li>Use the Ciallang TextMate grammar for TJS2 and .d.tjs syntax highlighting</li>
              <li>Add the Ciallang language server for diagnostics, completion, hover, navigation, and symbols</li>
              <li>Format code with cial-fmt through Reformat Code</li>
              <li>Prompt before downloading a missing Ciallang SDK, with Download, Cancel, and Don't Show Again actions</li>
              <li>Download, verify, install, and update the Ciallang SDK, including the Ciallang 0.1.1 language server JSON decoding fix</li>
              <li>Fix the bundled TextMate language configuration and add the Ciallang settings page and Tools actions</li>
            </ul>
        """.trimIndent()
    }

    signing {
        certificateChain.set(providers.environmentVariable("CERTIFICATE_CHAIN"))
        privateKey.set(providers.environmentVariable("PRIVATE_KEY"))
        password.set(providers.environmentVariable("PRIVATE_KEY_PASSWORD"))
    }

    publishing {
        token.set(providers.environmentVariable("PUBLISH_TOKEN"))
    }
}

tasks {
    // Set the JVM compatibility versions
    withType<JavaCompile> {
        sourceCompatibility = "21"
        targetCompatibility = "21"
    }

    withType<Copy> {
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }

}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}
