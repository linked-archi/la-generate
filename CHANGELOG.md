# Changelog

## 0.2.0 — unreleased

### Added

- A locked Meta inventory, a catalogue check covering 41 module templates and seven
  examples, and a packaged JAR test for all four RDF syntaxes.
- Ordered rendering of mixed question, query, viewpoint and narrative sections.
  Sections without an explicit key use their IRI local name or an order-based key.

- Sections that ask model questions (`arch:sectionAsks`): each question is asked in list order,
  pre-bound with `VALUES` — `?model` the deliverable's model, `?viewpoint` the section's
  viewpoint, the template's `arch:templateParameter` values — as la-gram, linked-archi-query and
  meta's question check send it.
- A question that cannot be asked is reported with the reason, never left out or run unbound: a
  required parameter without a value, a question set not loaded, a metamodel the question reads
  but the data lacks (probed as linked-archi-query probes, naming the Turtle to load), or a model
  that states no member with `arch:inModel`.
- A finding question with no answers reads "None found", with the concerns it checks.
- Each section lists the model's views that follow its viewpoint, with the elements each shows,
  and embeds a view's image where the model links one (`schema:image`) — also a section that asks
  no question, which presents its viewpoint's views alone.
- Bundled Markdown and HTML layouts for deliverables that ask questions; the rows as a reader
  sees them (labels for IRIs, a relationship by its type) beside the rows as returned.
- `--data` (repeatable) and `--param name=IRI` (repeatable). A required template parameter
  without a value is refused; `?model` is the data's only `arch:Model` when there is one.
- TriG, N-Quads and N-Triples input, read as one graph: every triple in the default graph, once.
- Tests: unit tests, and golden files of each of meta's ArchiMate 4.0 and 3.2 templates
  generated from that version's questions example model, and of each core template generated from
  the 4.0 one (`./gradlew syncMeta` refreshes the documents they read).

### Changed

- Java 25, RDF4J 6.1 (RDF 1.2 triple terms, as converters write them), Kotlin 2.3, Gradle 9.6.
- A data file that does not exist stops the run instead of being skipped with a warning.
- Library logging is at WARN, on stderr.
- `syncMeta` requires a prepared tree matching `gradle/meta.properties`. Refreshed
  Core and ArchiMate questions, examples and reviewed Markdown expectations.
- Layout lookup preserves the declared path and compound filename. A failed query,
  invalid section list, omitted dataset or missing required layout stops generation
  before replacing any existing document.
- `--format all` selects declared Markdown and HTML outputs. Unsupported requests
  including PDF and standalone diagram formats, and templates without sections,
  now exit with code 4. The interactive D3 HTML demo remains available for inline queries.

## 0.1.0

- Section queries (`arch:sectionQuery`) rendered through Handlebars layouts, with built-in
  Markdown, HTML, Mermaid and D3 fallbacks, and `$param` substitution.
