// Finds known vulnerabilities in what the build resolves, for Scan.java, by matching each module
// against a local copy of OSV's Maven database. Nothing about the project is sent anywhere.
// Read-only: it resolves classpaths, reads sources and JaCoCo's report, and writes one JSON file.
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentSkipListSet
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.testing.jacoco.tasks.JacocoReport

typealias Json = Map<String, Any?>

/** Orders versions as Maven's version order specification does. */
object Versions : Comparator<String> {
    private val qualifiers = listOf("alpha", "beta", "milestone", "rc", "snapshot", "", "sp")
    private val aliases = mapOf("ga" to "", "final" to "", "release" to "", "cr" to "rc")
    private val short = mapOf("a" to "alpha", "b" to "beta", "m" to "milestone")

    /** A number or a qualifier, with the separator before it. */
    private class Token(val hyphen: Boolean, val text: String, val number: java.math.BigInteger?) {
        val isNull get() = number?.signum() == 0 || (number == null && text.isEmpty())
    }

    private val parsed = ConcurrentHashMap<String, List<Token>>()

    private fun tokens(version: String) = parsed.computeIfAbsent(version, ::parse)

    private fun parse(version: String): List<Token> {
        val all = mutableListOf<Token>()
        var hyphen = true
        version.lowercase().split(Regex("(?<=[.\\-_])|(?=[.\\-_])")).let { pieces ->
            var pending = true
            for (piece in pieces) {
                if (piece == "." || piece == "-" || piece == "_") {
                    // An empty token counts as 0.
                    if (pending) all.add(Token(hyphen, "", 0.toBigInteger()))
                    hyphen = piece != "."
                    pending = true
                    continue
                }
                if (piece.isEmpty()) continue
                val runs = Regex("[0-9]+|[^0-9]+").findAll(piece).map { it.value }.toList()
                runs.forEachIndexed { i, run ->
                    if (i > 0) hyphen = true
                    if (run[0].isDigit()) all.add(Token(hyphen, "", run.toBigInteger()))
                    else {
                        val word = if (i + 1 < runs.size) short[run] ?: run else run
                        all.add(Token(hyphen, aliases[word] ?: word, null))
                    }
                }
                pending = false
            }
        }
        // Nulls go at the end, and before a hyphen or a qualifier: "1.0.0.RC1" is "1-RC1".
        for (i in all.indices.reversed()) {
            if (i == 0 || !all[i].isNull) continue
            val next = all.getOrNull(i + 1)
            if (next == null || !all[i].hyphen && (next.hyphen || next.number == null)) all.removeAt(i)
        }
        return all
    }

    private fun rank(word: String) = qualifiers.indexOf(word).let { if (it < 0) qualifiers.size else it }

    // ".qualifier" = "-qualifier" < "-number" < ".number"
    private fun kind(token: Token) = if (token.number == null) 0 else if (token.hyphen) 1 else 2

    private fun compare(a: Token, b: Token): Int {
        if (kind(a) != kind(b)) return kind(a).compareTo(kind(b))
        if (a.number != null && b.number != null) return a.number.compareTo(b.number)
        return compareValuesBy(a, b, { rank(it.text) }, { if (rank(it.text) == qualifiers.size) it.text else "" })
    }

    /** What a missing token counts as, beside this one. */
    private fun padding(other: Token) =
        if (other.number != null && !other.hyphen) Token(false, "", 0.toBigInteger())
        else Token(other.hyphen, "", null)

    override fun compare(a: String, b: String): Int {
        val (x, y) = tokens(a) to tokens(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val order = compare(x.getOrNull(i) ?: padding(y[i]), y.getOrNull(i) ?: padding(x[i]))
            if (order != 0) return order
        }
        return 0
    }

    fun isEarly(version: String) = tokens(version).any { it.number == null && rank(it.text) < 5 }

    private val variant = Regex("[.-]?((?:jre|jdk|java|android)[0-9]*)")
    private val word = Regex("[a-z]+")

    private fun variants(version: String) = variant.findAll(version.lowercase()).map { it.groupValues[1] }.toSet()

    /** This version without the Java variant it's built for, so "12.8.2.jre8" is "12.8.2". */
    fun plain(version: String) = variant.replace(version.lowercase(), "")

    /**
     * Whether a project on one version could take the other: the same Java variant, such as "jre" or
     * "jre8", no new word such as "preview", and not a date where the project has a number.
     */
    fun suits(from: String, to: String): Boolean {
        fun words(v: String) =
            word.findAll(v.lowercase()).map { it.value }.filter { it != "v" && it !in aliases && it !in qualifiers }.toSet()
        fun isDate(v: String) = v.takeWhile { it.isDigit() }.length >= 6
        return variants(from) == variants(to) && words(from).containsAll(words(to)) && (isDate(from) || !isDate(to))
    }

    fun jump(from: String, to: String) =
        if (!same(from, to, 1)) "major" else if (!same(from, to, 2)) "minor" else "patch"

    /** Whether the first numbers, such as major and minor, are the same. */
    fun same(a: String, b: String, count: Int): Boolean {
        fun number(v: String, i: Int) = v.lowercase().removePrefix("v").split('.', '-').getOrNull(i)?.toIntOrNull() ?: 0
        return (0 until count).all { number(a, it) == number(b, it) }
    }
}

object Osv {
    /** The ranges of versions: a "GIT" range names commits instead. */
    @Suppress("UNCHECKED_CAST")
    fun ranges(affected: Json): List<Json> =
        (affected["ranges"] as List<Json>? ?: emptyList()).filter { it["type"] != "GIT" }
}

/** OSV's Maven advisories, matched here so nothing about the project is sent anywhere. */
class Database(zip: File, smallest: Int = 1000) {
    private class Affected(val id: String, val versions: Set<String>, val ranges: List<List<Pair<String, String>>>)

    private val byPackage = HashMap<String, MutableList<Affected>>()
    private val records = HashMap<String, Json>()
    /** Every id and alias in the file, withdrawn ones included. */
    private val known = HashSet<String>()

    init {
        java.util.zip.ZipFile(zip).use { file ->
            file.entries().asSequence().filter { it.name.endsWith(".json") }.forEach { entry ->
                @Suppress("UNCHECKED_CAST")
                val record = file.getInputStream(entry).reader().use { JsonSlurper().parse(it) } as Json
                val id = record["id"] as String
                known.add(id)
                @Suppress("UNCHECKED_CAST")
                known.addAll(record["aliases"] as List<String>? ?: emptyList())
                if (record["withdrawn"] != null) return@forEach
                records[id] = record
                @Suppress("UNCHECKED_CAST")
                (record["affected"] as List<Json>? ?: emptyList()).forEach { affected ->
                    val pkg = affected["package"] as Json? ?: return@forEach
                    if (pkg["ecosystem"] != "Maven") return@forEach
                    val ranges =
                        Osv.ranges(affected).map { range ->
                            (range["events"] as List<Json>).flatMap { e -> e.map { it.key to it.value as String } }
                        }
                    byPackage.getOrPut(pkg["name"] as String) { mutableListOf() }
                        .add(Affected(id, (affected["versions"] as List<String>? ?: emptyList()).toSet(), ranges))
                }
            }
        }
        // An empty or truncated download must never read as "no vulnerabilities".
        if (records.size < smallest) throw java.io.IOException("only ${records.size} advisories in $zip")
    }

    /** When the newest advisory in the file changed. */
    val date: String = records.values.maxOf { it["modified"] as String }.take(10)

    // In version order, "0" first, with "introduced" before "fixed" at the same version.
    private val order =
        compareBy<Pair<String, String>> { it.second != "0" }.thenBy(Versions) { it.second }.thenBy { it.first != "introduced" }

    private fun inRange(version: String, events: List<Pair<String, String>>): Boolean {
        var affected = false
        events.sortedWith(order).forEach { (kind, at) ->
            when (kind) {
                "introduced" -> if (at == "0" || Versions.compare(version, at) >= 0) affected = true
                "fixed" -> if (Versions.compare(version, at) >= 0) affected = false
                "last_affected" -> if (Versions.compare(version, at) > 0) affected = false
            }
        }
        return affected
    }

    fun ids(name: String, version: String): Set<String> =
        byPackage[name].orEmpty()
            .filter { a -> a.versions.any { it == version || Versions.compare(it, version) == 0 } || a.ranges.any { inRange(version, it) } }
            .map { it.id }
            .toSortedSet()

    /**
     * The advisories that may affect a version that could be suggested. An advisory often names one
     * variant only, so its ranges are also tried without it: "jre8" sorts before "jre11".
     */
    fun suspected(name: String, version: String): Set<String> {
        val plain = Versions.plain(version)
        return ids(name, version) +
            byPackage[name].orEmpty()
                .filter { a -> a.ranges.any { r -> inRange(plain, r.map { (kind, at) -> kind to Versions.plain(at) }) } }
                .map { it.id }
                .toSortedSet()
    }

    /** Whether nothing is known about a version that could be suggested. */
    fun isClean(name: String, version: String) = suspected(name, version).isEmpty()

    fun advisory(id: String): Json = records.getValue(id)

    /** Whether the file has this advisory, by its id or an alias such as a CVE id. */
    fun knows(id: String) = id in known
}

/**
 * What to set when the download couldn't connect. The JVM reads neither `HTTPS_PROXY` nor the
 * system's proxy settings, only its own properties.
 */
fun proxyHint(failure: Throwable): String {
    val network =
        generateSequence(failure) { it.cause }.any {
            it is java.net.SocketException || it is java.net.UnknownHostException || it is java.net.http.HttpTimeoutException
        }
    if (!network) return ""
    System.getProperty("https.proxyHost")?.takeIf { it.isNotBlank() }?.let { return " It went through the proxy at $it:${System.getProperty("https.proxyPort") ?: "443"}." }
    val variable = listOf("HTTPS_PROXY", "https_proxy").firstOrNull { !System.getenv(it).isNullOrBlank() }
    val ignored = if (variable == null) "" else " Gradle's JVM doesn't read $variable."
    return "$ignored If a proxy is needed, set systemProp.https.proxyHost and systemProp.https.proxyPort in ~/.gradle/gradle.properties."
}

/** Downloads the database once, then asks only whether it has changed. */
fun database(directory: File): Pair<Database, Boolean> {
    val named = System.getenv("STERLING_OSV_DATABASE").orEmpty()
    val isMirror = named.startsWith("https://") || named.startsWith("http://")
    if (named.isNotBlank() && !isMirror) return Database(File(named), smallest = 1) to false
    val source = if (isMirror) named else "https://osv-vulnerabilities.storage.googleapis.com/Maven/all.zip"
    val zip = File(directory, "osv-maven.zip")
    val tag = File(directory, "osv-maven.etag")
    val request = HttpRequest.newBuilder(URI.create(source)).timeout(Duration.ofMinutes(5))
    // Read first: a copy that can't be read must be downloaded again, whatever its tag says.
    val cached =
        try {
            if (zip.isFile) Database(zip) else null
        } catch (e: Exception) {
            null
        }
    if (cached != null && tag.isFile) request.header("If-None-Match", tag.readText().trim())
    directory.mkdirs()
    val fresh = File(directory, "osv-maven.zip.part")
    try {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL).build()
        val answer = client.send(request.build(), HttpResponse.BodyHandlers.ofFile(fresh.toPath()))
        when (answer.statusCode()) {
            304 -> {
                fresh.delete()
                return (cached ?: throw java.io.IOException("it answered 304 to a request for the whole file")) to true
            }
            200 -> {
                val read =
                    try {
                        Database(fresh)
                    } catch (e: RuntimeException) {
                        throw java.io.IOException("what it sent isn't OSV's database", e)
                    }
                // Gone first: an old tag with a new file would make the next scan trust the wrong copy.
                tag.delete()
                Files.move(fresh.toPath(), zip.toPath(), StandardCopyOption.REPLACE_EXISTING)
                answer.headers().firstValue("etag").ifPresent { tag.writeText(it) }
                return read to true
            }
            else -> throw java.io.IOException("it answered ${answer.statusCode()}")
        }
    } catch (e: java.io.IOException) {
        fresh.delete()
        // Only the host is named: a mirror's URL can hold a password.
        val problem = "Can't download OSV's database from ${URI.create(source).host}: $e.${proxyHint(e)}"
        // An older copy still finds most of it.
        val old = cached ?: throw GradleException("$problem STERLING_OSV_DATABASE can name a copy or a mirror.", e)
        println("$problem Using an older copy, whose newest advisory is from ${old.date}.")
        return old to false
    }
}

/** One resolved module, and how the build came to that version. */
class Module(val name: String, val version: String) {
    val projects = ConcurrentSkipListSet<String>()
    val scopes = ConcurrentSkipListSet<String>()
    val controlledBy = ConcurrentSkipListSet<String>()
    val newer = ConcurrentHashMap<String, Json>()
    val usedBy = ConcurrentHashMap<String, Any>()
    val successors = ConcurrentHashMap<String, String>()
    /** Every release the project's repositories list, lowest first. */
    @Volatile var releases = listOf<String>()
    @Volatile var path = listOf<String>()
    /** False when the POM only redirects to another artifact, so no code of this module is here. */
    @Volatile var hasJar = false
    /** Set once, where the repositories can be asked. */
    val chosen = java.util.concurrent.atomic.AtomicBoolean()
    @Volatile var lowestClean: String? = null
    /** The newest clean, served release in lowestClean's minor: as small a change, with more fixes. */
    @Volatile var newestCleanPatch: String? = null
    @Volatile var leastVulnerable: Json? = null
    /** Releases it would have suggested that the repositories don't serve, with why. */
    val unavailable = ConcurrentHashMap<String, String>()
}

/** Why the repositories don't serve a release, by "group:name:version@type"; empty when they do. */
val refusals = ConcurrentHashMap<String, String>()

/** An HTTP status from Gradle's failure, such as a repository firewall's 403, or else its message. */
fun reason(failure: Throwable): String {
    val chain = generateSequence(failure) { it.cause }.toList()
    chain.firstNotNullOfOrNull { Regex("status code (\\d{3})").find(it.message.orEmpty()) }?.let { return "HTTP ${it.groupValues[1]}" }
    if (chain.any { it.message.orEmpty().startsWith("Could not find") }) return "not found"
    return chain.last().let { it.message?.lineSequence()?.first() ?: it.javaClass.simpleName }
}

/**
 * Whether the project's repositories serve a release, as a build would ask for it: a firewall can
 * answer HEAD with 200 and refuse the GET for a quarantined release. A refusal goes to [unavailable].
 */
fun served(project: Project, coordinates: String, type: String, unavailable: MutableMap<String, String>): Boolean {
    val key = "$coordinates@$type"
    // Not computeIfAbsent: resolving while holding the map's lock can deadlock with another task.
    val refusal =
        refusals[key] ?: run {
            val configuration = detached(project, key)
            val graph =
                configuration.incoming.resolutionResult.allDependencies
                    .filterIsInstance<org.gradle.api.artifacts.result.UnresolvedDependencyResult>().map { it.failure }
            val artifacts = configuration.incoming.artifactView { lenient(true) }.artifacts
            artifacts.artifacts
            (graph + artifacts.failures).firstOrNull()?.let(::reason).orEmpty().also { refusals[key] = it }
        }
    if (refusal.isNotEmpty()) unavailable[coordinates] = refusal
    return refusal.isEmpty()
}

val modules = ConcurrentHashMap<String, Module>()
val unresolved = ConcurrentSkipListSet<String>()
/** Projects with something to run that this script can't read, such as an Android module. */
val notScanned = sortedSetOf<String>()

fun isPlatform(component: ResolvedComponentResult) =
    component.variants.any { v ->
        v.attributes.keySet().any {
            it.name == "org.gradle.category" && v.attributes.getAttribute(it).toString().contains("platform")
        }
    }

/** A configuration of its own, to ask the project's repositories something. */
fun detached(project: Project, vararg dependencies: Any): Configuration =
    project.configurations.detachedConfiguration(*dependencies.map { project.dependencies.create(it) }.toTypedArray())
        .also {
            it.attributes.attribute(Usage.USAGE_ATTRIBUTE, project.objects.named(Usage::class.java, Usage.JAVA_RUNTIME))
        }

/** The versions Spring's dependency management plugin sets, and which line of the build sets each. */
class Management(private val project: Project) {
    // The Spring plugins' classes aren't visible here, so their public methods are called by name.
    private val extension = project.extensions.findByName("dependencyManagement")
    private val versions = call(extension, "getManagedVersions") as Map<*, *>? ?: emptyMap<String, String>()
    /** The build's own entries, its changed version properties included. */
    private val own = mutableSetOf<String>()
    private val boms = linkedSetOf<String>()

    init {
        // What the plugin would write to a published POM: imported BOMs, and the build's own entries.
        val pom = groovy.util.Node(null, "project")
        call(extension, "getPomConfigurer")?.let { configurer ->
            configurer.javaClass.interfaces.first { it.simpleName == "PomDependencyManagementConfigurer" }
                .getMethod("configurePom", groovy.util.Node::class.java).invoke(configurer, pom)
        }
        pom.depthFirst().filterIsInstance<groovy.util.Node>().filter { name(it) == "dependency" }.forEach { entry ->
            val parts = entry.children().filterIsInstance<groovy.util.Node>().associate { name(it) to it.text() }
            val module = "${parts["groupId"]}:${parts["artifactId"]}"
            if (parts["scope"] == "import") boms.add("$module:${parts["version"]}") else own.add(module)
        }
        project.plugins.findPlugin("org.springframework.boot")?.let {
            boms.add(it.javaClass.getField("BOM_COORDINATES").get(null) as String)
        }
    }

    private fun call(target: Any?, method: String) = target?.let { it.javaClass.getMethod(method).invoke(it) }

    private fun name(node: groovy.util.Node) = node.name().toString().substringAfter('}')

    /** What sets this version, or null when it isn't managed. */
    fun source(name: String, version: String): String? {
        if (versions[name] != version) return null
        if (name in own) return "constraint"
        return "platform " + (boms.firstOrNull { manages(it, name, version) } ?: "in dependencyManagement { }")
    }

    private fun manages(bom: String, name: String, version: String) =
        detached(project, project.dependencies.platform(bom), name).incoming.resolutionResult.root.dependencies
            .filterIsInstance<ResolvedDependencyResult>()
            .any { it.selected.moduleVersion?.run { "$group:${this.name}:${this.version}" } == "$name:$version" }
}

/** Each module on this classpath, and for a vulnerable one what sets its version. */
fun collect(
    project: String,
    scope: String,
    root: ResolvedComponentResult,
    management: Management,
    pinned: Set<String>,
    isVulnerable: (String, String) -> Boolean,
) {
    val paths = LinkedHashMap<Any, List<String>>()
    val constrained = HashMap<Any, String>()
    paths[root.id] = emptyList()
    // Breadth first, so each path is the shortest.
    val queue = ArrayDeque(listOf(root))
    val seen = mutableListOf<ResolvedComponentResult>()
    while (queue.isNotEmpty()) {
        val component = queue.removeFirst()
        val path = paths.getValue(component.id)
        component.dependencies.forEach { edge ->
            if (edge !is ResolvedDependencyResult) {
                unresolved.add("$project $scope: ${edge.requested}")
                return@forEach
            }
            val target = edge.selected
            val id = target.id
            if (edge.isConstraint) {
                // Of several platforms, the one that asks for the version the build got.
                val asked = (edge.requested as? ModuleComponentSelector)?.version
                if (isPlatform(component) && path.isNotEmpty() && asked == (id as? ModuleComponentIdentifier)?.version) {
                    val bom = path.firstOrNull { !it.startsWith("project ") }
                    constrained.putIfAbsent(id, if (bom != null) "platform $bom" else "constraint in ${path.last()}")
                }
                return@forEach
            }
            if (id in paths) return@forEach
            paths[id] =
                path +
                    when (id) {
                        is ModuleComponentIdentifier -> "${id.group}:${id.module}:${id.version}"
                        is ProjectComponentIdentifier -> "project ${id.buildTreePath}"
                        else -> id.displayName
                    }
            queue.add(target)
            seen.add(target)
        }
    }
    // Declared with a version of its own: the project's line, whatever a platform says.
    val versioned =
        root.dependencies.filter { !it.isConstraint }
            .mapNotNull { it.requested as? ModuleComponentSelector }
            .filter { it.version.isNotEmpty() }
            .associate { "${it.group}:${it.module}" to it.version }
    seen.forEach { component ->
        val id = component.id as? ModuleComponentIdentifier ?: return@forEach
        if (isPlatform(component)) return@forEach
        val name = "${id.group}:${id.module}"
        val module = modules.computeIfAbsent("$name:${id.version}") { Module(name, id.version) }
        val path = paths.getValue(id)
        module.projects.add(project)
        module.scopes.add(scope)
        if (!isVulnerable(name, id.version)) return@forEach
        synchronized(module) { if (module.path.isEmpty() || path.size < module.path.size) module.path = path }
        val external = path.first { !it.startsWith("project ") }
        val elsewhere =
            if (versioned[name] == id.version) null
            else
                management.source(name, id.version)
                    ?: constrained[id]
                    ?: "constraint".takeIf { "$name:${id.version}" in pinned }
        module.controlledBy.add(
            elsewhere ?: if (external == "$name:${id.version}") "direct" else "transitive $external"
        )
    }
}

/** The version line named by "platform group:name:version" or "transitive group:name:version". */
val coordinates = Regex("""^(?:platform|transitive) (([^ :]+:[^ :]+):([^ :]+))$""")

val importLine = Regex("""^import\s+(?:static\s+)?([\w.]+?)(\.\*)?\s*;""")

val releaseDirectory = Regex("^META-INF/versions/[0-9]+/")

/** The project's own files that import a package of these jars, with whether a test covers each. */
fun uses(project: Project, main: Set<File>, tests: Set<File>, jars: List<File>, covered: Map<String, Boolean>): Map<String, Any> {
    val packages =
        jars.flatMap { jar ->
            java.util.zip.ZipFile(jar).use { zip ->
                zip.entries().asSequence().map { it.name.replaceFirst(releaseDirectory, "") }
                    .filter { it.endsWith(".class") && '/' in it && !it.startsWith("META-INF/") }
                    .map { it.substringBeforeLast('/').replace('/', '.') }
                    .toList()
            }
        }.toSet()
    if (packages.isEmpty()) return emptyMap()
    return (main + tests).filter { file ->
            file.useLines { lines ->
                lines.mapNotNull { importLine.find(it) }.any { match ->
                    // A class import names the package before its first capitalised part.
                    val name = match.groupValues[1]
                    val pkg = name.split('.').takeWhile { it.isEmpty() || !it[0].isUpperCase() }.joinToString(".")
                    pkg in packages
                }
            }
        }
        .associate { file ->
            val pkg = file.useLines { l -> l.firstOrNull { it.startsWith("package ") } }.orEmpty()
                .removePrefix("package ").substringBefore(';').trim().replace('.', '/')
            file.relativeTo(project.rootDir).invariantSeparatorsPath to
                (if (file in tests) "test" else covered["$pkg/${file.name}"] ?: "unknown")
        }
}

/** Which source files JaCoCo saw a test run, from the last report. */
fun covered(report: File?): Map<String, Boolean> {
    if (report == null || !report.isFile) return emptyMap()
    // The JDK's own parser: one on the build's classpath may not know the feature below.
    val factory = javax.xml.parsers.DocumentBuilderFactory.newDefaultInstance()
    factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
    val builder = factory.newDocumentBuilder()
    // The default handler also prints "[Fatal Error]", as if the scan had failed.
    builder.setErrorHandler(org.xml.sax.helpers.DefaultHandler())
    val packages =
        try {
            builder.parse(report).getElementsByTagName("sourcefile")
        } catch (e: org.xml.sax.SAXException) {
            // A build that was stopped leaves half a report.
            println("Can't read $report, so whether a test covers a file is unknown.")
            return emptyMap()
        }
    return (0 until packages.length).associate { i ->
        val file = packages.item(i) as org.w3c.dom.Element
        val counters = file.childNodes
        val run =
            (0 until counters.length).mapNotNull { counters.item(it) as? org.w3c.dom.Element }
                .any { it.tagName == "counter" && it.getAttribute("type") == "INSTRUCTION" && it.getAttribute("covered") != "0" }
        "${(file.parentNode as org.w3c.dom.Element).getAttribute("name")}/${file.getAttribute("name")}" to run
    }
}

/** Every release of a module that the project's repositories list, lowest first. */
fun releases(project: Project, name: String): List<String> {
    val all = ConcurrentSkipListSet<String>()
    val configuration = detached(project, "$name:+@pom")
    configuration.resolutionStrategy.componentSelection.all {
        // Turning each one down makes Gradle go through them all.
        all.add(candidate.version)
        reject("only listing them")
    }
    configuration.incoming.resolutionResult.root
    return all.filterNot(Versions::isEarly).sortedWith(Versions)
}

/** Where Maven says this artifact has moved, from this version's POM. */
fun relocation(project: Project, name: String, version: String): String? {
    val pom = detached(project, "$name:$version@pom").incoming.artifactView { lenient(true) }.files.firstOrNull() ?: return null
    val block = Regex("<relocation>(.*?)</relocation>", RegexOption.DOT_MATCHES_ALL).find(pom.readText()) ?: return null
    fun part(tag: String) = Regex("<$tag>\\s*(.*?)\\s*</$tag>").find(block.groupValues[1])?.groupValues?.get(1)
    val (group, artifact) = name.split(':')
    return "${part("groupId") ?: group}:${part("artifactId") ?: artifact}"
}

@Suppress("UNCHECKED_CAST")
fun fixes(advisory: Json): Map<String, List<String>> =
    (advisory["affected"] as List<Json>? ?: emptyList())
        .filter { (it["package"] as Json?)?.get("ecosystem") == "Maven" }
        .groupBy({ (it["package"] as Json)["name"] as String }) { Osv.ranges(it) }
        .mapValues { (_, ranges) ->
            ranges.flatten().flatMap { it["events"] as List<Json> }.mapNotNull { it["fixed"] as String? }.distinct()
        }

/** The later versions a project on this one could take, lowest first. */
fun later(db: Database, module: Module): List<String> {
    if (module.releases.isEmpty()) return fixedVersions(db, module).filter { Versions.suits(module.version, it) }
    return module.releases.filter { Versions.compare(it, module.version) > 0 && Versions.suits(module.version, it) }
}

/** What the advisories name as fixed, for a repository that doesn't list its versions. */
fun fixedVersions(db: Database, module: Module): List<String> {
    val found = mutableSetOf<String>()
    val versions = ArrayDeque(listOf(module.version))
    // A fixed version can have an advisory of its own, whose fix is then a candidate too.
    while (versions.isNotEmpty()) {
        db.ids(module.name, versions.removeFirst())
            .flatMap { fixes(db.advisory(it))[module.name].orEmpty() }
            .filter { Versions.compare(it, module.version) > 0 && !Versions.isEarly(it) }
            .forEach { if (found.add(it)) versions.add(it) }
    }
    return found.sortedWith(Versions)
}

/** How many releases to try for one suggestion, so a repository that refuses them all can't stall the scan. */
val TRIES = 10

/** The release to move to, from those the repositories serve, or the least vulnerable when none is clean. */
fun choose(project: Project, db: Database, m: Module) {
    if (!m.chosen.compareAndSet(false, true)) return
    val type = if (m.hasJar) "jar" else "pom"
    fun served(version: String) = served(project, "${m.name}:$version", type, m.unavailable)
    val later = later(db, m)
    val clean = later.filter { db.isClean(m.name, it) }
    val lowest = clean.take(TRIES).firstOrNull(::served)
    m.lowestClean = lowest
    if (lowest != null) {
        // Newest first; a release the firewall holds back gives way to the one below it, and
        // lowestClean, already served, ends the line when the tries run out.
        m.newestCleanPatch =
            clean.filter { Versions.same(it, lowest, 2) && Versions.compare(it, lowest) > 0 }
                .reversed().take(TRIES).firstOrNull(::served) ?: lowest
        return
    }
    val count = db.ids(m.name, m.version).size
    // Fewest advisories first; the sort keeps version order among equals.
    m.leastVulnerable =
        later.map { it to db.suspected(m.name, it) }.filter { it.second.size < count }.sortedBy { it.second.size }
            .take(TRIES).firstOrNull { served(it.first) }
            ?.let { mapOf("version" to it.first, "advisories" to it.second) }
}

val advisoryId = Regex("""\b(CVE-\d{4}-\d{4,}|GHSA(-[a-z0-9]{4}){3})\b""", RegexOption.IGNORE_CASE)

/** An id as OSV writes it: "CVE-" upper case, a GHSA id's parts lower case. */
fun osvId(id: String) = if (id.startsWith("cve", ignoreCase = true)) id.uppercase() else "GHSA" + id.drop(4).lowercase()

/**
 * Advisory ids that the build files, buildSrc's and included builds' among them, the version
 * catalogs and `SECURITY.md` name, with the files naming each. Other Markdown, such as a
 * changelog, names past and non-Java advisories, so it isn't read.
 */
fun named(root: File): Map<String, Set<String>> {
    val skipped = setOf("build", "out", "target", "node_modules")
    val build =
        root.walkTopDown().onEnter { it == root || !(it.name.startsWith(".") || it.name in skipped) }
            .filter { f -> f.isFile && (f.name.endsWith(".gradle") || f.name.endsWith(".gradle.kts") || f.name.endsWith(".versions.toml") || f.name == "gradle.properties") }
    val security = listOf("", ".github", "docs").map { File(File(root, it), "SECURITY.md") }.filter { it.isFile }
    val found = sortedMapOf<String, MutableSet<String>>()
    (build + security).distinct().forEach { file ->
        advisoryId.findAll(file.readText()).forEach {
            found.getOrPut(osvId(it.value)) { sortedSetOf() }.add(file.relativeTo(root).invariantSeparatorsPath)
        }
    }
    return found
}

fun scan(db: Database, refreshed: Boolean, named: Map<String, Set<String>>): Json {
    val findings =
        modules.values.sortedWith(compareBy<Module> { it.name }.thenBy(Versions) { it.version }).mapNotNull { m ->
            val ids = db.ids(m.name, m.version)
            if (ids.isEmpty()) return@mapNotNull null
            val clean = m.lowestClean
            linkedMapOf(
                "module" to m.name,
                "version" to m.version,
                "jar" to m.hasJar,
                "lowestClean" to clean,
                "newestCleanPatch" to m.newestCleanPatch,
                "jump" to clean?.let { Versions.jump(m.version, it) },
                "leastVulnerable" to m.leastVulnerable,
                "unavailable" to m.unavailable.toSortedMap(),
                "successors" to m.successors.toSortedMap(),
                "controlledBy" to m.controlledBy,
                "newer" to m.newer.toSortedMap(),
                "path" to m.path,
                "projects" to m.projects,
                "scopes" to m.scopes,
                "usedBy" to m.usedBy.toSortedMap(),
                "advisories" to
                    ids.map { id ->
                        val a = db.advisory(id)
                        @Suppress("UNCHECKED_CAST")
                        linkedMapOf(
                            "id" to id,
                            "cve" to (a["aliases"] as List<String>? ?: emptyList()).filter { it.startsWith("CVE-") },
                            "severity" to (a["database_specific"] as Json?)?.get("severity"),
                            "summary" to a["summary"],
                            "fixed" to fixes(a)[m.name].orEmpty(),
                            "url" to "https://osv.dev/vulnerability/$id",
                        )
                    },
            )
        }
    return linkedMapOf(
        "schemaVersion" to 1,
        "database" to mapOf("newestAdvisory" to db.date, "refreshed" to refreshed),
        "scanned" to modules.size,
        "notScanned" to notScanned,
        "findings" to findings,
        // Ids the project names that the database doesn't have: a clean version may not be clean of them.
        "notInDatabase" to named.filterKeys { !db.knows(it) }.map { (id, files) -> mapOf("id" to id, "files" to files) },
    )
}

gradle.projectsEvaluated {
    // Init scripts also run in included builds such as build-logic; scan the main build only.
    if (gradle.parent != null) return@projectsEvaluated
    val directory = File(rootProject.projectDir, "build/sterling-agent")
    val loaded = lazy { database(directory) }
    val (java, rest) = rootProject.allprojects.partition { it.pluginManager.hasPlugin("java") }
    rest.filter { p -> p.configurations.names.any { it.endsWith("untimeClasspath") } }.mapTo(notScanned) { it.path }
    val collectors =
        java.map { project ->
            // Every source set's: main, test, and any other, such as a suite of integration tests.
            val scopes =
                project.extensions.getByType(JavaPluginExtension::class.java).sourceSets
                    .map { it.runtimeClasspathConfigurationName }
                    .filter { it in project.configurations.names }
            val classpaths =
                scopes.map { it to project.configurations.getByName(it).incoming.resolutionResult.rootComponent }
            // Both: a module can have one version when it runs and another in the tests.
            val files =
                scopes.map {
                    project.configurations.getByName(it).incoming
                        .artifactView {
                            lenient(true)
                            componentFilter { it is ModuleComponentIdentifier }
                        }
                        .artifacts
                }
            val report =
                if (!project.pluginManager.hasPlugin("jacoco")) null
                else
                    project.tasks.withType(JacocoReport::class.java).findByName("jacocoTestReport")
                        ?.reports?.xml?.outputLocation?.orNull?.asFile
            project.tasks.register("sterlingCollectModules") {
                doLast {
                    val db = loaded.value.first
                    val management = Management(project)
                    classpaths.forEach { (scope, root) ->
                        // The build's own constraints { }, which hold a version whatever the parent asks for.
                        val pinned =
                            project.configurations.getByName(scope).allDependencyConstraints
                                .map { "${it.group}:${it.name}:${it.version}" }.toSet()
                        collect(project.path, scope, root.get(), management, pinned) { name, version ->
                            db.ids(name, version).isNotEmpty()
                        }
                    }
                    val sets = project.extensions.getByType(JavaPluginExtension::class.java).sourceSets
                    fun javaFiles(all: Iterable<SourceSet>) =
                        all.flatMap { it.java.srcDirs }.filter { it.isDirectory }
                            .flatMap { d -> d.walk().filter { it.isFile && it.name.endsWith(".java") }.toList() }
                            .toSet()
                    val main = javaFiles(listOf(sets.getByName("main")))
                    val tests = javaFiles(sets) - main
                    val tested = covered(report)
                    val here = modules.values.filter { project.path in it.projects && db.ids(it.name, it.version).isNotEmpty() }
                    if (here.isEmpty()) return@doLast
                    // A module can have several, such as one with a classifier for native code.
                    val jars =
                        files.flatMap { it.artifacts }.groupBy({
                            val id = it.id.componentIdentifier as ModuleComponentIdentifier
                            "${id.group}:${id.module}:${id.version}"
                        }) { it.file }
                    val downloaded = files.all { it.failures.isEmpty() }
                    here.forEach { m ->
                        val own = jars["${m.name}:${m.version}"].orEmpty().distinct()
                        // A jar that failed to download is still on the classpath.
                        if (own.isNotEmpty() || !downloaded) m.hasJar = true
                        m.usedBy.putAll(uses(project, main, tests, own.filter { it.name.endsWith(".jar") }, tested))
                        // Not computeIfAbsent: resolving can wait for a project another task
                        // holds while that task waits for this entry.
                        if (m.releases.isEmpty()) m.releases = releases(project, m.name)
                        choose(project, db, m)
                        // The line to change is a platform's or a parent's: say what newer ones exist.
                        m.controlledBy.mapNotNull { coordinates.find(it)?.groupValues }.forEach { (whole, line, name, version) ->
                            if (m.newer.containsKey(line)) return@forEach
                            // A platform is only a POM; a parent has a jar when the one in the build has.
                            val type = if (whole.startsWith("platform ") || line !in jars) "pom" else "jar"
                            val newer =
                                releases(project, name)
                                    .filter { Versions.compare(it, version) > 0 && Versions.suits(version, it) }
                                    .reversed()
                            fun newest(parts: Int) =
                                newer.filter { Versions.same(it, version, parts) }
                                    .take(TRIES).firstOrNull { served(project, "$name:$it", type, m.unavailable) }
                            m.newer[line] = mapOf("sameMinor" to newest(2), "sameMajor" to newest(1))
                        }
                        // A redirect's new name is wanted even when a later release has no advisory.
                        if (!m.hasJar || m.lowestClean == null) {
                            val newest = m.releases.lastOrNull { Versions.suits(m.version, it) }
                            listOfNotNull(m.version, newest).firstNotNullOfOrNull {
                                relocation(project, m.name, it)
                            }?.let { m.successors[it] = "Maven's relocation" }
                            db.ids(m.name, m.version).map { fixes(db.advisory(it)) }.forEach { all ->
                                all.filter { (name, fixed) -> name != m.name && fixed.isNotEmpty() }.keys
                                    .forEach { m.successors.putIfAbsent(it, "named by the advisory, not checked") }
                            }
                        }
                    }
                }
            }
        }
    val root = rootProject.projectDir
    rootProject.tasks.register("sterlingCveScan") {
        dependsOn(collectors)
        doLast {
            if (collectors.isEmpty()) {
                val others = if (notScanned.isEmpty()) "" else " Not scanned: $notScanned"
                throw GradleException("No project here applies the java plugin, so nothing was checked.$others")
            }
            // A module that isn't resolved isn't checked, so a partial result would read as clean.
            if (unresolved.isNotEmpty()) {
                throw GradleException("These aren't resolved, so they can't be checked:\n  " + unresolved.joinToString("\n  "))
            }
            val (db, refreshed) = loaded.value
            val result = scan(db, refreshed, named(root))
            directory.mkdirs()
            File(directory, "cves.json").writeText(JsonOutput.prettyPrint(JsonOutput.toJson(result)) + "\n")
            @Suppress("UNCHECKED_CAST")
            val findings = result["findings"] as List<Json>
            findings.forEach { f ->
                val worst = (f["advisories"] as List<Json>).groupingBy { it["severity"] ?: "UNKNOWN" }.eachCount()
                val lowest = f["lowestClean"]
                val newest = f["newestCleanPatch"]
                val target =
                    when {
                        f["jar"] != true -> "no jar, only a redirect"
                        lowest == null -> "no clean release found"
                        newest == lowest -> lowest
                        else -> "$newest (lowest clean $lowest)"
                    }
                @Suppress("UNCHECKED_CAST")
                val unavailable = f["unavailable"] as Map<String, String>
                val refused =
                    unavailable.entries.take(3).joinToString { (release, why) -> "$release: $why" } +
                        (if (unavailable.size > 3) " and ${unavailable.size - 3} more" else "")
                val skipped = if (refused.isEmpty()) "" else " (not served: $refused)"
                println("${f["module"]}:${f["version"]} -> $target$skipped, ${(f["advisories"] as List<*>).size} advisories $worst ${f["controlledBy"]}")
            }
            val vulnerable = findings.filter { it["jar"] == true }
            val stuck = vulnerable.count { it["lowestClean"] == null }
            println("${vulnerable.size} vulnerable of ${result["scanned"]} modules, $stuck with no clean release to move to; newest advisory ${db.date}")
            if (notScanned.isNotEmpty()) println("Not scanned, no java plugin: ${notScanned.joinToString()}")
            @Suppress("UNCHECKED_CAST")
            (result["notInDatabase"] as List<Json>).forEach {
                println("Named here, not in OSV's database: ${it["id"]} (${(it["files"] as Set<*>).joinToString()})")
            }
        }
    }
}
