import java.net.URLClassLoader
import java.util.ServiceLoader
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.shadow)
}

group = "dev.thinkami"
version = "0.0.3"

/** Relocation target. Kept in one place so it cannot drift from the JAR contents. */
val shadedPackage = "dev.thinkami.d1jdbc.shaded"

repositories {
    mavenCentral()
}

dependencies {
    // kotlin-stdlib is the only runtime dependency (PLAN.md §1). The Kotlin plugin adds it implicitly.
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
 * Seeding tool for visual checks in DataGrip.
 *
 * Lives in its own source set so it ends up in neither the distribution JAR nor the tests,
 * and sees only the driver itself.
 */
val seed = sourceSets.create("seed") {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

tasks.register<JavaExec>("seedD1") {
    description = "Loads seed.sql into real D1 (skips if the connection environment variables are missing)"
    group = "application"
    classpath = seed.runtimeClasspath
    mainClass.set("dev.thinkami.d1jdbc.seed.SeedD1Kt")
    args(layout.projectDirectory.file("seed.sql").asFile.path)
    // Connection settings pass through environment variables. The build script never touches the values.
    environment(System.getenv())
}

/**
 * Detects classes that the shaded JAR failed to relocate.
 * The distribution must not clash with the stdlib of Kotlin-based hosts such as DataGrip, so check mechanically.
 */
abstract class VerifyShadowRelocation : DefaultTask() {

    @get:InputFile
    abstract val jarFile: RegularFileProperty

    /** Class entry prefixes that must not remain in the JAR. */
    @get:Input
    abstract val forbiddenPrefixes: ListProperty<String>

    /** Prefix of the relocated classes. If none exist, the relocation settings are not taking effect. */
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
                "Unrelocated classes remain in " + jar.name + " (count: " + offenders.size + "): " +
                    offenders.take(10).joinToString(", "),
            )
        }
        if (relocatedCount == 0) {
            throw GradleException(
                "No classes under " + relocated + " in " + jar.name + " (relocation is not taking effect)",
            )
        }
        logger.lifecycle("Relocation check OK: " + jar.name + " / relocated classes: " + relocatedCount)
    }
}

/**
 * Verifies that the driver is discoverable from the distribution JAR alone.
 *
 * DataGrip is expected to detect the Driver class just by putting the custom JAR on the classpath,
 * so mechanically check that the service file survives and ServiceLoader finds the driver.
 */
abstract class VerifyServiceRegistration : DefaultTask() {

    @get:InputFile
    abstract val jarFile: RegularFileProperty

    /** Type name of the service to verify. */
    @get:Input
    abstract val serviceType: Property<String>

    @TaskAction
    fun verify() {
        val jar = jarFile.get().asFile
        val service = serviceType.get()
        val entryName = "META-INF/services/$service"

        val declared = ZipFile(jar).use { zip ->
            val entry = zip.getEntry(entryName)
                ?: throw GradleException("$entryName is missing from ${jar.name}")
            zip.getInputStream(entry).bufferedReader().readLines()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
        }
        if (declared.size != 1) {
            throw GradleException("$entryName should list exactly 1 provider, but lists ${declared.size}: $declared")
        }

        val className = declared.single()
        val classEntry = className.replace('.', '/') + ".class"
        val hasClass = ZipFile(jar).use { zip -> zip.getEntry(classEntry) != null }
        if (!hasClass) {
            throw GradleException("$className referenced by $entryName is missing from ${jar.name}")
        }

        // Detach from Gradle's own classpath to prove the JAR is discoverable on its own.
        val platform = ClassLoader.getPlatformClassLoader()
        URLClassLoader(arrayOf(jar.toURI().toURL()), platform).use { loader ->
            val serviceClass = Class.forName(service, false, platform)
            val found: List<Any> = ServiceLoader.load(serviceClass, loader).toList()
            val foundNames = found.map { provider -> provider.javaClass.name }
            if (foundNames != listOf(className)) {
                throw GradleException(
                    "ServiceLoader on ${jar.name} alone did not find exactly $className: $foundNames",
                )
            }
        }
        logger.lifecycle("Service registration OK: ${jar.name} / $service = $className")
    }
}

/** Verifies that runtime dependencies are only kotlin-stdlib and its transitive dependencies (PLAN.md §1). */
abstract class VerifyRuntimeDependencies : DefaultTask() {

    @get:Input
    abstract val dependencyIds: ListProperty<String>

    /** Allowed modules in `group:name` form. */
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
                "Runtime dependencies include something other than kotlin-stdlib: " + unexpected.joinToString(", "),
            )
        }
        logger.lifecycle("Runtime dependencies OK: " + dependencyIds.get().joinToString(", "))
    }
}

tasks.shadowJar {
    // Lets KotlinModuleMetadataTransformer process every duplicate .kotlin_module.
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    // kotlin-stdlib pulls in org.jetbrains:annotations transitively, so relocate that too.
    relocate("kotlin", "$shadedPackage.kotlin")
    relocate("org.jetbrains", "$shadedPackage.org.jetbrains")
    relocate("org.intellij", "$shadedPackage.org.intellij")
}

val verifyShadowRelocation = tasks.register<VerifyShadowRelocation>("verifyShadowRelocation") {
    description = "Verifies that the shaded JAR has no unrelocated classes"
    group = "verification"
    jarFile.set(tasks.shadowJar.flatMap { it.archiveFile })
    forbiddenPrefixes.set(listOf("kotlin/", "org/jetbrains/", "org/intellij/"))
    relocatedPrefix.set(shadedPackage.replace('.', '/') + "/kotlin/")
}

val verifyServiceRegistration = tasks.register<VerifyServiceRegistration>("verifyServiceRegistration") {
    description = "Verifies that ServiceLoader finds the driver from the shaded JAR alone"
    group = "verification"
    jarFile.set(tasks.shadowJar.flatMap { it.archiveFile })
    serviceType.set("java.sql.Driver")
}

// Bound to shadowJar rather than check, to keep always-run unit tests separate from distribution checks.
tasks.shadowJar {
    finalizedBy(verifyShadowRelocation, verifyServiceRegistration)
}

val verifyRuntimeDependencies = tasks.register<VerifyRuntimeDependencies>("verifyRuntimeDependencies") {
    description = "Verifies that runtime dependencies are only kotlin-stdlib and its transitive dependencies"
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
