import java.net.URLClassLoader
import java.util.ServiceLoader
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.shadow)
}

group = "dev.thinkami"
version = "0.0.3-SNAPSHOT"

/** relocation 先。JAR の中身とこの値がずれないよう 1 箇所で持つ。 */
val shadedPackage = "dev.thinkami.d1jdbc.shaded"

repositories {
    mavenCentral()
}

dependencies {
    // ランタイム依存は kotlin-stdlib のみ（PLAN.md §1）。Kotlin プラグインが暗黙に追加する。
    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.kotest.assertions.core)
    testImplementation(libs.kotest.property)
    testImplementation(libs.mockwebserver)
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks.test {
    useJUnitPlatform()
}

/**
 * DataGrip 目視確認用のシード投入ツール。
 *
 * 配布 JAR にもテストにも混ぜたくないので独立したソースセットに置き、
 * ドライバー本体だけを見えるようにする。
 */
val seed = sourceSets.create("seed") {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

tasks.register<JavaExec>("seedD1") {
    description = "seed.sql を実 D1 へ投入する（接続情報の環境変数が無い場合はスキップする）"
    group = "application"
    classpath = seed.runtimeClasspath
    mainClass.set("dev.thinkami.d1jdbc.seed.SeedD1Kt")
    args(layout.projectDirectory.file("seed.sql").asFile.path)
    // 接続情報は環境変数から伝播させる。ビルドスクリプトでは値に触れない。
    environment(System.getenv())
}

/**
 * shaded JAR の relocate 漏れを検出する。
 * DataGrip 等の Kotlin 製ホストと stdlib が衝突しないことが配布物の前提のため、機械的に検証する。
 */
abstract class VerifyShadowRelocation : DefaultTask() {

    @get:InputFile
    abstract val jarFile: RegularFileProperty

    /** JAR に残っていてはならないクラスエントリの接頭辞。 */
    @get:Input
    abstract val forbiddenPrefixes: ListProperty<String>

    /** relocate 済みクラスが置かれる接頭辞。1 つも無ければ relocation 設定が効いていない。 */
    @get:Input
    abstract val relocatedPrefix: Property<String>

    @TaskAction
    fun verify() {
        val jar = jarFile.get().asFile
        val forbidden = forbiddenPrefixes.get()
        val relocated = relocatedPrefix.get()

        val offenders = mutableListOf<String>()
        var relocatedCount = 0
        ZipFile(jar).use { zip ->
            for (entry in zip.entries()) {
                val name = entry.name
                if (!name.endsWith(".class")) continue
                if (forbidden.any { name.startsWith(it) }) offenders.add(name)
                if (name.startsWith(relocated)) relocatedCount++
            }
        }

        if (offenders.isNotEmpty()) {
            throw GradleException(
                "relocate されていないクラスが " + jar.name + " に " + offenders.size + " 件残っています: " +
                    offenders.take(10).joinToString(", "),
            )
        }
        if (relocatedCount == 0) {
            throw GradleException(
                relocated + " 配下のクラスが " + jar.name + " にありません（relocation 設定が効いていません）",
            )
        }
        logger.lifecycle("relocation 検証 OK: " + jar.name + " / relocate 済みクラス " + relocatedCount + " 件")
    }
}

/**
 * 配布 JAR だけでドライバーが発見されることを検証する。
 *
 * DataGrip は Custom JAR を classpath に置くだけで Driver class を自動検出する前提のため、
 * サービス登録ファイルの生存と ServiceLoader での発見可能性を機械的に確かめる。
 */
abstract class VerifyServiceRegistration : DefaultTask() {

    @get:InputFile
    abstract val jarFile: RegularFileProperty

    /** 検証するサービスの型名。 */
    @get:Input
    abstract val serviceType: Property<String>

    @TaskAction
    fun verify() {
        val jar = jarFile.get().asFile
        val service = serviceType.get()
        val entryName = "META-INF/services/$service"

        val declared = ZipFile(jar).use { zip ->
            val entry = zip.getEntry(entryName)
                ?: throw GradleException("$entryName が ${jar.name} にありません")
            zip.getInputStream(entry).bufferedReader().readLines()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
        }
        if (declared.size != 1) {
            throw GradleException("$entryName の記載は 1 件であるべきですが ${declared.size} 件でした: $declared")
        }

        val className = declared.single()
        val classEntry = className.replace('.', '/') + ".class"
        val hasClass = ZipFile(jar).use { zip -> zip.getEntry(classEntry) != null }
        if (!hasClass) {
            throw GradleException("$entryName が指す $className が ${jar.name} にありません")
        }

        // Gradle 自身の classpath から切り離し、JAR 単独で発見できることを確かめる。
        val platform = ClassLoader.getPlatformClassLoader()
        URLClassLoader(arrayOf(jar.toURI().toURL()), platform).use { loader ->
            val serviceClass = Class.forName(service, false, platform)
            val found: List<Any> = ServiceLoader.load(serviceClass, loader).toList()
            val foundNames = found.map { provider -> provider.javaClass.name }
            if (foundNames != listOf(className)) {
                throw GradleException(
                    "${jar.name} 単独の ServiceLoader で $className が 1 件発見されませんでした: $foundNames",
                )
            }
        }
        logger.lifecycle("サービス登録 OK: ${jar.name} / $service = $className")
    }
}

/** ランタイム依存が kotlin-stdlib とその推移的依存だけであることを検証する（PLAN.md §1）。 */
abstract class VerifyRuntimeDependencies : DefaultTask() {

    @get:Input
    abstract val dependencyIds: ListProperty<String>

    /** `group:name` 形式で許可するモジュール。 */
    @get:Input
    abstract val allowedModules: SetProperty<String>

    @TaskAction
    fun verify() {
        val allowed = allowedModules.get()
        val unexpected = dependencyIds.get().filterNot { id ->
            allowed.contains(id.split(":").take(2).joinToString(":"))
        }

        if (unexpected.isNotEmpty()) {
            throw GradleException(
                "ランタイム依存に kotlin-stdlib 以外が含まれています: " + unexpected.joinToString(", "),
            )
        }
        logger.lifecycle("ランタイム依存 OK: " + dependencyIds.get().joinToString(", "))
    }
}

tasks.shadowJar {
    // KotlinModuleMetadataTransformer が重複する .kotlin_module をすべて処理できるようにする。
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    // kotlin-stdlib は org.jetbrains:annotations を推移的に持つため、そちらも relocate する。
    relocate("kotlin", "$shadedPackage.kotlin")
    relocate("org.jetbrains", "$shadedPackage.org.jetbrains")
    relocate("org.intellij", "$shadedPackage.org.intellij")
}

val verifyShadowRelocation = tasks.register<VerifyShadowRelocation>("verifyShadowRelocation") {
    description = "shaded JAR に relocate 漏れが無いことを検証する"
    group = "verification"
    jarFile.set(tasks.shadowJar.flatMap { it.archiveFile })
    forbiddenPrefixes.set(listOf("kotlin/", "org/jetbrains/", "org/intellij/"))
    relocatedPrefix.set(shadedPackage.replace('.', '/') + "/kotlin/")
}

val verifyServiceRegistration = tasks.register<VerifyServiceRegistration>("verifyServiceRegistration") {
    description = "shaded JAR 単独でドライバーが ServiceLoader から発見できることを検証する"
    group = "verification"
    jarFile.set(tasks.shadowJar.flatMap { it.archiveFile })
    serviceType.set("java.sql.Driver")
}

// ユニットテストの常時実行と配布物の検証を分けるため、check ではなく shadowJar に紐づける。
tasks.shadowJar {
    finalizedBy(verifyShadowRelocation, verifyServiceRegistration)
}

val verifyRuntimeDependencies = tasks.register<VerifyRuntimeDependencies>("verifyRuntimeDependencies") {
    description = "ランタイム依存が kotlin-stdlib とその推移的依存だけであることを検証する"
    group = "verification"
    dependencyIds.set(
        configurations.runtimeClasspath.flatMap { runtimeClasspath ->
            runtimeClasspath.incoming.artifacts.resolvedArtifacts.map { artifacts ->
                artifacts.map { it.id.componentIdentifier.displayName }.sorted()
            }
        },
    )
    allowedModules.set(setOf("org.jetbrains.kotlin:kotlin-stdlib", "org.jetbrains:annotations"))
}

tasks.check {
    dependsOn(verifyRuntimeDependencies)
}
