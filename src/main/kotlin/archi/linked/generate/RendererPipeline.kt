package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import com.github.jknack.handlebars.Handlebars
import com.github.jknack.handlebars.io.FileTemplateLoader
import com.github.jknack.handlebars.io.ClassPathTemplateLoader
import java.io.File
import java.io.StringWriter
import java.io.Writer

/** Match declared formats and exact resources to the registered layouts. */
object RendererPipeline {
    private val json = ObjectMapper()
    private const val FORMATS = "https://meta.linked.archi/core-deliverable-templates#"
    private val declarations = mapOf(
        "markdown" to setOf(FORMATS + "MarkdownFormat", "text/markdown"),
        "html" to setOf(FORMATS + "HTMLFormat", "text/html")
    )

    fun documentFormats(formats: Collection<String>): List<String> =
        declarations.filterValues { names -> formats.isEmpty() || formats.any { it in names } }.keys.toList()

    /** Static check for the catalogue's keyed layouts. Rendering also checks actual root accesses. */
    fun omittedSections(layout: String, sections: List<TemplateSection>): List<TemplateSection> {
        // A path such as inventory.questions reads the section under its first name.
        val keys = createHandlebars(null).compileInline(layout).collectReferenceParameters()
            .map { it.substringBefore('.').substringBefore('[') }.toSet()
        return if ("sections" in keys) emptyList() else sections.filterNot { it.resultKey in keys }
    }

    fun formats(template: DeliverableTemplate, requested: String): List<String> {
        val supported = documentFormats(template.formats)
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
        source: File? = null,
        verifiedLayout: String? = null
    ): String {
        require(format != "all") { "Render one output format at a time" }
        formats(template, format)
        if (format == "d3") {
            require(hbsFile == null) { "D3 uses its own interactive HTML layout" }
            return renderD3Fallback(context)
        }
        val writer = StringWriter()
        writeLayout(template, context, format, templatesDir, hbsFile, debug, source, verifiedLayout, writer)
        val rendered = writer.toString()
        validateFormat(rendered, format)
        return rendered
    }

    private fun writeLayout(
        template: DeliverableTemplate, context: RenderContext, format: String, templatesDir: File?,
        hbsFile: File?, debug: Boolean, source: File?, verifiedLayout: String?, writer: Writer
    ) {
        // A fixed document layout can contain static headings for every section. For an
        // excerpt, only an explicit override may replace the ordered section layout.
        val file = resolveLayout(template, format, templatesDir, hbsFile, source)
            ?.takeIf { hbsFile != null || context.sections.size == template.sections.size }
        val name = file?.nameWithoutExtension ?: if (format == "html") "questions-html" else "questions"
        if (debug) println("[debug] Using layout: ${file ?: name}")
        // Standalone #each / #if lines would otherwise insert blank lines inside Markdown tables.
        val handlebars = createHandlebars(file?.parentFile, format == "markdown" && "review" in context.meta)
            .prettyPrint(file == null || format == "markdown")
        val compiled = if (verifiedLayout != null) handlebars.compileInline(verifiedLayout) else handlebars.compile(name)
        val bindings = context.toHandlebarsContext()
        // Record actual root accesses, including dynamic lookups and empty datasets.
        val used = mutableSetOf<String>()
        val tracked = object : Map<String, Any?> by bindings {
            override fun get(key: String): Any? {
                used.add(key)
                return bindings[key]
            }
        }
        compiled.apply(tracked, writer)
        if ("sections" !in used) {
            val missing = context.sections.map { it.resultKey }.filterNot { it in used }
            require(missing.isEmpty()) { "Layout '$name' omitted sections: ${missing.joinToString()}" }
        }
    }

    private fun validateFormat(start: String, format: String) {
        val content = start.trimStart()
        require(content.isNotEmpty()) { "Layout produced an empty document" }
        val isHtml = content.startsWith("<!DOCTYPE html", true) || content.startsWith("<html", true)
        require((format == "html") == isHtml) { "Layout did not produce the requested $format document" }
    }

    internal fun writeDocument(run: DocumentRun, writer: Writer) {
        val checked = run.inspection.templates.single()
        writeIssue(Issue(run.format, requireNotNull(checked.template), checked.layoutText, run.context, run.facts()), writer)
    }

    /** Use exactly the layout bytes verified at preflight. Insert the scope after
     * the HTML body tag or YAML front matter before forwarding the rest unchanged. */
    internal fun writeIssue(issue: Issue, writer: Writer) {
        val template = issue.template.copy(templateResource = null)
        formats(template, issue.format)
        val html = issue.format == "html"
        val header = createHandlebars(null, protectMarkdown = !html).prettyPrint(true)
            .compile(if (html) "scope-html" else "scope")
        val scoped = ScopedWriter(writer, issue.format) {
            header.apply(issue.facts.header(issue.context, issue.layoutText == null), writer)
        }
        writeLayout(template, issue.context, issue.format, null, null, false, null, issue.layoutText, scoped)
        scoped.finish()
    }

    private class ScopedWriter(
        private val target: Writer, private val format: String, private val header: () -> Unit
    ) : Writer() {
        private var prefix: StringBuilder? = StringBuilder()
        private var threshold = 4096

        override fun write(chars: CharArray, off: Int, len: Int) {
            checkCancellation()
            val pending = prefix ?: return target.write(chars, off, len)
            val take = minOf(threshold - pending.length, len)
            pending.append(chars, off, take)
            if (pending.length == threshold) {
                if (!start(pending.toString(), false)) {
                    if (threshold >= MAX_OUTPUT) outputLimit()
                    threshold *= 2
                }
                if (take < len) write(chars, off + take, len - take)
            }
        }

        private fun start(text: String, last: Boolean): Boolean {
            // Avoid deciding the media type halfway through its opening token.
            if (!last && text.trimStart().length < 14) return false
            validateFormat(text, format)
            val at = if (format == "html") {
                val match = Regex("""<body\b[^>]*>""", RegexOption.IGNORE_CASE).find(text)
                if (match == null && !last) return false
                requireNotNull(match) { "The HTML layout needs a body for the issue metadata." }.range.last + 1
            } else if (text.startsWith("---\n") || text.startsWith("---\r\n")) {
                val match = Regex("""\r?\n---\r?\n""").find(text, 4)
                if (match == null && !last) return false
                match?.let { it.range.last + 1 } ?: 0
            } else 0
            prefix = null
            if (at > 0) {
                target.write(text, 0, at)
                target.write("\n")
            }
            header()
            target.write("\n")
            target.write(text, at, text.length - at)
            return true
        }

        fun finish() { prefix?.let { start(it.toString(), true) } }
        override fun flush() = target.flush()
        override fun close() = finish()
    }

    private fun createHandlebars(templatesDir: File?, protectMarkdown: Boolean = false): Handlebars {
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
            fun field(value: Any?): String {
                val text = value?.toString().orEmpty()
                if (!protectMarkdown) return text
                // A label cannot introduce an image, link, code span, raw HTML tag or emphasis,
                // and a backslash in it cannot escape the character the layout writes next. An
                // ampersand that starts no character reference and an underscore inside a word
                // mark nothing and stay readable.
                return mdText(text).replace(Regex("&(?=#?[A-Za-z0-9]{1,32};)"), "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                    .replace("[", "&#91;").replace("]", "&#93;").replace("`", "&#96;").replace("\\", "&#92;")
                    .replace("*", "&#42;").replace("~", "&#126;")
                    .replace(Regex("(?<![\\p{L}\\p{N}])_|_(?![\\p{L}\\p{N}])"), "&#95;")
            }
            // The same text where it starts a line or a list item: there a first "#", "-", "+",
            // "=" or "1." would open a heading, a list or a rule.
            fun lead(value: Any?): String {
                val text = field(value)
                if (!protectMarkdown) return text
                return Regex("^(?:[-#=+]|\\d{1,9}[.)])").replace(text) { match ->
                    match.value.dropLast(1) + "&#${match.value.last().code};"
                }
            }
            registerHelper("md-field") { context: Any?, _: com.github.jknack.handlebars.Options -> field(context) }
            registerHelper("md-lead") { context: Any?, _: com.github.jknack.handlebars.Options -> lead(context) }
            registerHelper("md-text") { context: Any?, _: com.github.jknack.handlebars.Options -> mdText(lead(context)) }
            registerHelper("md-row") { context: Any?, _: com.github.jknack.handlebars.Options ->
                (context as? Iterable<*>)?.joinToString(" | ", "| ", " |") { mdText(field(it)).replace("|", "\\|") } ?: ""
            }
            // An identifier as code. A code span shows its content as written, so nothing is
            // escaped: the two characters that could end the span are replaced.
            registerHelper("md-code") { context: Any?, _: com.github.jknack.handlebars.Options ->
                "`" + context?.toString().orEmpty().replace('`', '\'').replace(Regex("\\s+"), " ") + "`"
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
