plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.1.0"
    id("org.jetbrains.intellij.platform") version "2.7.1"
    id("antlr")
}

group = "org.github"
version = "1.1.0"

sourceSets {
    main {
        java {
            srcDirs("src/main/gen", "src/main/kotlin")
        }
        resources {
            srcDirs("src/main/resources")
        }
    }
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

// Configure IntelliJ Platform Gradle Plugin
// Read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html
dependencies {
    antlr("org.antlr:antlr4:4.13.2") { // use ANTLR version 4
        exclude("com.ibm.icu", "icu4j")
    }

    implementation("org.antlr:antlr4-intellij-adaptor:0.1")
    implementation("org.apache.commons:commons-compress:1.27.1")

    intellijPlatform {
        intellijIdeaCommunity("2025.2.2")
        plugin("com.redhat.devtools.lsp4ij:0.30.3")
        plugin("PsiViewer:252.23892.248")
        plugin("com.google.ide-perf:1.3.2")
        bundledPlugin("org.intellij.intelliLang")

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
            1.1.0
            <ul>
              <li>接入 Ciallang Language Server：诊断、补全、悬停、跳转、文档符号与工作区符号</li>
              <li>接入 cial-fmt：支持 Reformat Code 与格式化错误提示</li>
              <li>自动下载、校验、安装并更新 Ciallang SDK</li>
              <li>新增 Ciallang 设置页与 Tools 菜单操作</li>
            </ul>
        """.trimIndent()
    }
}

tasks {

    generateGrammarSource {
        include("**/TJS2*.g4")

        arguments.add("-package")
        arguments.add("org.github.tjs2")
        arguments.add("-Xexact-output-dir")
        outputDirectory = file("$projectDir/src/main/gen/org/github/tjs2")
    }

    compileKotlin {
        dependsOn(generateGrammarSource)
    }

    compileTestKotlin {
        dependsOn(generateTestGrammarSource)
    }

    // Set the JVM compatibility versionÍs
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
