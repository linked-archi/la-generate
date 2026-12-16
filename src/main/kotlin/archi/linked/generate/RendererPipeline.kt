package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import com.github.jknack.handlebars.Handlebars
import com.github.jknack.handlebars.io.FileTemplateLoader
import com.github.jknack.handlebars.io.ClassPathTemplateLoader
import java.io.File

/** Match declared formats and exact resources to the registered layouts. */
object RendererPipeline {
    private val json = ObjectMapper()
    private const val FORMATS = "https://meta.linked.archi/core-deliverable-templates#"
    private val declarations = mapOf(
        "markdown" to setOf(FORMATS + "MarkdownFormat", "text/markdown"),
        "html" to setOf(FORMATS + "HTMLFormat", "text/html")
    )

    fun formats(template: DeliverableTemplate, requested: String): List<String> {
        val supported = declarations.filterValues { names ->
            template.formats.isEmpty() || template.formats.any { it in names }
        }.keys
        if (requested == "all") {
            if (template.formats.isEmpty()) throw UnsupportedDeliverable(
                "No arch:templateHasFormat for ${template.label}. Choose markdown or html explicitly."
            )
            val excluded = template.formats.filter { iri -> declarations.values.none { iri in it } }
            if (excluded.isNotEmpty()) System.err.println("Skipping unsupported formats: ${excluded.joinToString()}")
            if (supported.isNotEmpty()) return supported.toList()
        }
        if (requested in supported) return listOf(requested)
        // The playground's interactive HTML export only accepts inline query tables.
        if (requested == "d3" && "html" in supported && template.sections.all { it.query.isNotBlank() }) {
            return listOf(requested)
        }
        throw UnsupportedDeliverable(
            "Unsupported format '$requested' for ${template.label}. Available: ${supported.joinToString().ifEmpty { "none" }}"
        )
    }

    /** Preserve compound extensions. Only use a Markdown resource for Markdown, likewise for HTML. */
    fun layoutFormat(name: String): String? = when {
        name.endsWith(".md.hbs") || name.endsWith("-markdown.hbs") -> "markdown"
        name.endsWith(".html.hbs") || name.endsWith("-html.hbs") -> "html"
        name.endsWith(".mmd.hbs") || name.endsWith("-mermaid.hbs") -> "mermaid"
        name.endsWith(".puml.hbs") || name.endsWith("-plantuml.hbs") -> "plantuml"
        name.endsWith(".d2.hbs") || name.endsWith("-d2.hbs") -> "d2"
        else -> null
    }

    private fun resolveLayout(
        template: DeliverableTemplate, format: String, templatesDir: File?, hbsFile: File?, source: File?
    ): File? {
        if (hbsFile != null) {
            require(hbsFile.isFile && hbsFile.name.endsWith(".hbs")) { "Cannot read Handlebars layout $hbsFile" }
            require(layoutFormat(hbsFile.name)?.let { it == format } != false) {
                "Layout $hbsFile does not match '$format'"
            }
            return hbsFile.absoluteFile
        }
        val root = (templatesDir ?: source?.absoluteFile?.parentFile)?.canonicalFile
        val resource = template.templateResource
        if (resource != null && (layoutFormat(resource) ?: format) == format) {
            require(root != null && root.isDirectory) { "Provide --templates-dir for layout '$resource'" }
            require(resource.endsWith(".hbs") && !File(resource).isAbsolute && ':' !in resource &&
                '\\' !in resource && ".." !in resource.split('/')) { "Invalid local layout '$resource'" }
            // --templates-dir can name the package root or the templates/ directory itself.
            val paths = if (templatesDir == null) listOf(resource) else listOf(resource, resource.removePrefix("templates/"))
            for (relative in paths.distinct()) {
                val file = File(root, relative).canonicalFile
                require(file.toPath().startsWith(root.toPath())) { "Layout '$resource' escapes $root" }
                if (file.isFile) return file
            }
            throw IllegalArgumentException("Cannot resolve layout '$resource' under $root")
        }
        if (templatesDir == null) return null
        require(templatesDir.isDirectory) { "Missing layout directory $templatesDir" }
        val base = resource?.substringAfterLast('/')?.removeSuffix(".md.hbs")?.removeSuffix(".html.hbs")
            ?: template.label.lowercase().replace(Regex("[^a-z0-9]+"), "-")
        val name = if (format == "html") "$base-html.hbs" else "$base.hbs"
        val file = File(templatesDir, name).canonicalFile
        require(file.toPath().startsWith(templatesDir.canonicalFile.toPath())) { "Layout outside $templatesDir" }
        return file.takeIf { it.isFile }
    }

    fun render(
        template: DeliverableTemplate,
        context: RenderContext,
        format: String,
        templatesDir: File?,
        hbsFile: File?,
        debug: Boolean = false,
        source: File? = null
    ): String {
        require(format != "all") { "Render one output format at a time" }
        formats(template, format)
        if (format == "d3") {
            require(hbsFile == null) { "D3 uses its own interactive HTML layout" }
            return renderD3Fallback(context)
        }
        // A fixed document layout can contain static headings for every section. For an
        // excerpt, only an explicit override may replace the ordered section layout.
        val file = resolveLayout(template, format, templatesDir, hbsFile, source)
            ?.takeIf { hbsFile != null || context.sections.size == template.sections.size }
        val name = file?.nameWithoutExtension ?: if (format == "html") "questions-html" else "questions"
        if (debug) println("[debug] Using layout: ${file ?: name}")
        val compiled = createHandlebars(file?.parentFile).prettyPrint(file == null).compile(name)
        val bindings = context.toHandlebarsContext()
        // Record actual root accesses, including dynamic lookups and empty datasets.
        val used = mutableSetOf<String>()
        val tracked = object : Map<String, Any?> by bindings {
            override fun get(key: String): Any? {
                used.add(key)
                return bindings[key]
            }
        }
        val rendered = compiled.apply(tracked)
        require(rendered.isNotBlank()) { "Layout '$name' produced an empty document" }
        val isHtml = rendered.trimStart().startsWith("<!DOCTYPE html", ignoreCase = true) ||
            rendered.trimStart().startsWith("<html", ignoreCase = true)
        require((format == "html") == isHtml) { "Layout '$name' did not produce the requested $format document" }
        if ("sections" !in used) {
            val missing = context.sections.map { it.resultKey }.filterNot { it in used }
            require(missing.isEmpty()) { "Layout '$name' omitted sections: ${missing.joinToString()}" }
        }
        return rendered
    }

    private fun createHandlebars(templatesDir: File?): Handlebars {
        val loader = if (templatesDir != null && templatesDir.isDirectory) {
            FileTemplateLoader(templatesDir, ".hbs")
        } else {
            ClassPathTemplateLoader("/templates", ".hbs")
        }
        return Handlebars(loader).apply {
            // Register helpers for diagram generation
            registerHelper("mermaid-id") { context: Any?, _: com.github.jknack.handlebars.Options ->
                // Sanitize a label for use as a Mermaid node ID
                context.toString().replace(Regex("[^a-zA-Z0-9]"), "_")
            }
            registerHelper("short-type") { context: Any?, _: com.github.jknack.handlebars.Options ->
                // Extract short type name from IRI
                context.toString().substringAfterLast('#').substringAfterLast('/')
            }
            registerHelper("json") { context: Any?, _: com.github.jknack.handlebars.Options ->
                json.writeValueAsString(context)
            }
            // Markdown: text on one line, a table row and its rule, cells escaped.
            registerHelper("md-text") { context: Any?, _: com.github.jknack.handlebars.Options ->
                mdText(context?.toString() ?: "")
            }
            registerHelper("md-row") { context: Any?, _: com.github.jknack.handlebars.Options ->
                (context as? Iterable<*>)?.joinToString(" | ", "| ", " |") { mdText(it?.toString() ?: "").replace("|", "\\|") } ?: ""
            }
            registerHelper("md-rule") { context: Any?, _: com.github.jknack.handlebars.Options ->
                (context as? Iterable<*>)?.joinToString(" | ", "| ", " |") { "---" } ?: ""
            }
            // {{plural 3 "element"}} → "3 elements"
            registerHelper("plural") { context: Any?, options: com.github.jknack.handlebars.Options ->
                val n = (context as? Number)?.toInt() ?: 0
                val noun = options.param<Any?>(0)?.toString() ?: ""
                "$n $noun" + if (n == 1) "" else "s"
            }
        }
    }

    private fun mdText(s: String): String = s.trim().replace(Regex("\\s*\\n\\s*"), " ")

    private fun renderD3Fallback(context: RenderContext): String {
        val jsonData = json.writeValueAsString(context.toHandlebarsContext()).replace("<", "\\u003c")
        val template = this::class.java.classLoader.getResource("d3-interactive.html")?.readText()
            ?: error("d3-interactive.html template not found in resources")
        val title = esc(context.meta["title"].toString())
        val meta = "${esc(context.meta["date"].toString())} · ${esc(context.meta["status"].toString())}"
        return template
            .replace("{{TITLE}}", title)
            .replace("{{META}}", meta)
            .replace("{{DATA}}", jsonData)
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
