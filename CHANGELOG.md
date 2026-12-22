# Changelog

## 0.4.1 — unreleased

### Added

- "Release your own module" says how a metamodel made in Metamodel Studio
  becomes a module: the `module.json` to write beside the documents that the
  studio generates.

## 0.4.0 — 2026-12-22

### Added

- Modules of an organization's own: a folder with `module.json`, the Turtle
  files it names and its layouts, given with `--module` to `list`, `inspect`,
  `generate` and `render`. Its digest, the SHA-256 of the listing of its files,
  is computed at every run and can be computed again with `sha256sum`;
  `--module-sha256 id=SHA256` refuses any other.
- `la-generate module check FOLDER` checks a module without a model and prints
  its files and its digest.
- The issue block names each module a run read, with its version and digest,
  and the digest is part of the request ID. A saved result names the modules
  as `inspection.modules`; `render` needs each of them at the same digest.
- `review` in `module.json` approves the module's own questions, and the
  inline SELECTs of its own templates, for a project review. A review that a
  module's approval let ask names whose approvals did, in the issue block and
  as `reviewApprovals` in the receipt.
- "Release your own module", with the example in `examples/modules`.

### Fixed

- A section placed under its result key holds its `questions`, `viewpoint` and
  `views`, as the layouts page says, not only the keys of its questions.
- A layout that reads a section by a path, such as `inventory.questions`, is no
  longer refused as leaving the section out.
- A question that needs an ontology no metamodel of the model loads says what
  loads it in the model commands, in place of the address of a file.

## 0.3.0 — 2026-12-21

### Changed

- The GitHub Actions example downloads the ZIP of a release and checks it against
  `SHA256SUMS`, instead of building the tool from the source.
- A relationship without a name is shown by its ends, "Availability Search →
  Booking Engine", in place of its type, so that two relationships of one type
  can be told apart in a question that does not list their ends. Its type stays
  in the question's type column.
- Explicit files hold a value given for a parameter that names a class to that
  class, as the model commands do: "--param focus=<…> is not of class <…>",
  once for every question that takes it.

### Fixed

- A review no longer refuses a relationship whose edit or sources are recorded
  with `prov:wasGeneratedBy` or `prov:wasDerivedFrom`, as la-gram, a converter
  or an agent record them. A derived relationship is told by its derivation
  certainty or its derived graph.
- A refusal gives each reason once, with the number of questions it stops,
  where a parameter of the wrong class was repeated for each question.
- A review that selects a derived relationship is refused with the code
  `derived-relationship`, naming the relationship, in place of the general
  message about the scope index.

## 0.2.0 — 2026-12-18

### Added

- Offline `list` and `inspect` commands with model-driven template discovery,
  verified assets, evidence checks and versioned JSON reports.
- Model-driven `generate` for whole models or individual project cycles. Supports
  complete documents, marked partial drafts, section excerpts and typed JSON.
- Optional `runId`, `sectionId` and `occurrenceId` in version 1 JSON. Complete
  and partial receipts include the request ID alongside the file checksum.
  Earlier version 1 documents remain readable.
- Structured JSON diagnostics for model commands. Follow a missing view,
  restricted question or query failure to the affected section and occurrence.
- Preflight checks for ambiguous parameter declarations, IRI constraints,
  selected review membership, named SELECTs and conflicting dataset policies.
- An isolated local generation worker with a heap cap, deadline, cancellation
  and cumulative query limits. Stream and verify the issue before replacement.
- Heap sampling for a small review and the 64 MiB output boundary, with
  regression tests for blocked input, queries and rendering.
- Internal reader for saved version 1 documents, with repeatable request and
  question occurrence identifiers. Validate RDF cell shapes and scope blank
  nodes to a single result table.
- A three-review example, scope and result schemas, verified layouts and
  restricted queries with separate change and read-only context roles.
- Updated Backstage, EDGY, Zachman and Acme inputs. Check the JVM results
  against the published ArchiMate 3.2 and 4.0 question cases.
- Compare template discovery and question results with the published kernel
  for named and merged graphs, with and without inferred types.
- RDF bindings for inline inputs. Duplicate values and missing placeholders
  fail before an output file is replaced.
- Catalogue checks for individual question results, inline row values and columns
  used by Markdown and HTML layouts.
- A locked Meta inventory, a catalogue check covering 41 module templates and seven
  examples, and a packaged JAR test for all four RDF syntaxes.
- Ordered rendering of mixed question, query, viewpoint and narrative sections.
  Sections without an explicit key use their IRI local name or an order-based key.
- Markdown and HTML issues state the request ID, the asset inventory digest and the
  generator version. A contents table gives the questions asked, not asked and with
  findings for each section. Each question cites its IRI, and one asked again names
  the section that described it first.
- Accessible HTML issues: one `main`, labelled sections, a name and scoped header
  cells for every table, and the occurrence ID on each question heading.
- The `md-lead` and `md-code` layout helpers, and `iri`, `occurrenceId` and
  `firstAsked` for each question in the layout context.
- A table of supported templates and formats, and of what replaces each
  explicit-file option in the model commands. An option written for the other way of
  calling the tool exits 2 with a line that says where it belongs.
- Checks of every issued document: allowed HTML elements and attributes, unique IDs,
  links that resolve, the outline, and the same headings and table cells in Markdown
  and HTML, also with hostile names in the model, the review index and the metadata.
- `render` writes a saved JSON result as Markdown or HTML without the model and
  without asking a question again. The document is the one `generate` writes,
  under the request ID of the result. `--sha256` ties the file to its receipt,
  and the receipt of `render` names the result it read. A draft needs
  `--allow-partial`. A result that disagrees with itself or was made from other
  assets is refused, and an earlier file stays as it was.
- Optional `generator` in version 1 JSON: the build that asked the questions. It
  is no part of the request ID. An issue rendered by another build names both.
- A release on GitHub has the distribution ZIP, the single JAR and `SHA256SUMS`. The
  ZIP is the one the build ran through its launcher on Linux, macOS and Windows.
- The schema marks the text kept for the layouts (`rows`, `displayColumns`,
  `displayRows`, `context.data`) as not normative. The typed result is `columns`
  and `terms`.
- A review document is complete when each viewpoint the template requires has
  an approved view: exit 0 without `--allow-partial`. A question that no project
  review asks is a declared exclusion. It is listed as not asked with the reason,
  counted in the issue block and in `unavailable`, and reported as a
  `query-policy` diagnostic in the new state `excluded` with severity `info`. It
  leaves a template `ready` and a document `complete`. A missing view still makes
  a draft. A result that an earlier build wrote as a draft stays one.
- `returns-views.trig` and `scopes-returns-views.json` in the review example: the
  Returns review with all seven views, issued as a complete document.
- User documentation in `docs/`: installing, a first document, guides for finding a
  template, generating, reviewing one project, reading an issued document, saved
  results and pipelines, pages for authors of templates and layouts, and a reference
  of commands, templates, diagnostics, limits and the JSON result. It is built with
  MkDocs Material, is in the distribution ZIP as Markdown, and the Documentation
  workflow publishes it from `main` where GitHub Pages is enabled.
- `checkDocs` holds the documentation to the distribution: the help text of every
  command, every example of the guides, run as written, and the links between pages.
- `checkDistribution` runs the ZIP through its launcher with Java alone and records
  each document's digest. The workflow repeats it on Linux, macOS and Windows and
  compares every document byte for byte.
- Argument files are documented and part of the distribution check: a request kept in
  one, `la-generate @request.txt`, reads the same in every shell.
- The distribution holds the Architecture Decisions extension. A model that conforms to
  ArchiMate and to the extension is listed, inspected and generated from without
  `--assets`, and the questions of Core about relationships follow the links of a decision.
  The files of the extension are inputs of a request only for such a model, and
  no part of the request ID of any other. `decisions.trig` in the review example
  holds a decision record.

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

- On a POSIX system a document that replaces a file keeps that file's permissions, and a new
  document gets those of any file created in its directory, as the `umask` gives them. Until now
  every document was readable and writable by its owner only, whatever it replaced.
- The Windows launcher gives Java the class path as `lib\*`. Naming every JAR passed
  the line length of `cmd.exe` when the distribution was unpacked under a path of
  about 70 characters or more.
- The README is an introduction with the build and test instructions. What it said
  about the commands, reviews, results, diagnostics, limits, templates and layouts is
  in `docs/`, and the guide of the review example in `docs/guide/reviews.md`.
- Model-driven questions can look up verified metamodel labels and abstract type
  flags. This prevents inferred abstract types from multiplying findings.
- In the model commands the verified assets name every term they define. A label
  that the model gives to a metamodel type, a viewpoint, a concern or a question
  is not used. The model names its own resources.
- In the model commands a name in a Markdown issue is text. It cannot add a
  heading, list, link, image, emphasis, code or HTML, or end a table cell. This
  now covers titles, viewpoints, concerns, reasons, severities, the review's owner
  and approver and the metadata, not only table cells and labels.
- Local generation checks query deadlines while reading results and honours
  thread interruption before publishing a document.
- Combine dependency notices, licences and ProGuard rules at shared paths in
  the standalone JAR. Reject duplicate archive entries during packaging.
- Keep Markdown table rows together and preserve projected columns for empty results.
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
