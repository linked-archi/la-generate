# Commands and options

la-generate is called in one of two ways, which cannot be mixed.

| Call | Reads | Use it to |
| --- | --- | --- |
| `la-generate list`, `inspect`, `generate`, `render` | One model, and the verified definitions | Find out what a model supports and issue documents |
| `la-generate` with `--template-file` and `--data` | The files or the endpoint you name | Try a template or a layout while you write it |

An option written for the other way exits 2 with a line that says where it belongs. Every command
takes `--help` and `--version`, and reads arguments from a file named with `@`:
see [keeping a request in a file](../guide/automation.md#keep-a-request-in-a-file).

## list

Lists the templates of the model's metamodel with their readiness, formats, inputs and evidence.
With a review index it also lists the reviews and what one has to look at in another.
See [Find a template](../guide/templates.md).

```text title="la-generate list --help"
Usage: la-generate list [-hV] [--json] [--whole-model] [--assets=<stage>]
                        [--cycle=<cycle>] [--format=<format>]
                        [--manifest=<manifest>] --model=<file>
                        [--project=<project>] [--scope-file=<scopeFile>]
                        [--section=<section>] [--template=<template>]
                        [--param=name=IRI]...
Check deliverable readiness offline without executing document queries.
      --assets=<stage>      Verified stage containing inventory.json and tree/
      --cycle=<cycle>       Review cycle IRI
      --format=<format>     Document format (markdown, html) or structured
                              result (json)
  -h, --help                Show this help message and exit.
      --json                Write the machine-readable report
      --manifest=<manifest> Metamodel IRI for a model lacking conformance
      --model=<file>        Local RDF model file
      --param=name=IRI      Repeat for distinct names. Use model=IRI to select
                              a model.
      --project=<project>   Project IRI
      --scope-file=<scopeFile>
                            Version 1 review index
      --section=<section>   Only this section order
      --template=<template> Template IRI or unambiguous local name
  -V, --version             Print version information and exit.
      --whole-model         Explicitly select the entire model
```

## inspect

Checks one template for one selection and format, without asking a question: its sections with
their questions, its layout, and what is missing. It takes the options of `list` and needs
`--template`. With a review index it also needs `--project` and `--cycle`, or `--whole-model`.

```text title="la-generate inspect --help"
Usage: la-generate inspect [-hV] [--json] [--whole-model] [--assets=<stage>]
                           [--cycle=<cycle>] [--format=<format>]
                           [--manifest=<manifest>] --model=<file>
                           [--project=<project>] [--scope-file=<scopeFile>]
                           [--section=<section>] [--template=<template>]
                           [--param=name=IRI]...
Check deliverable readiness offline without executing document queries.
      --assets=<stage>      Verified stage containing inventory.json and tree/
      --cycle=<cycle>       Review cycle IRI
      --format=<format>     Document format (markdown, html) or structured
                              result (json)
  -h, --help                Show this help message and exit.
      --json                Write the machine-readable report
      --manifest=<manifest> Metamodel IRI for a model lacking conformance
      --model=<file>        Local RDF model file
      --param=name=IRI      Repeat for distinct names. Use model=IRI to select
                              a model.
      --project=<project>   Project IRI
      --scope-file=<scopeFile>
                            Version 1 review index
      --section=<section>   Only this section order
      --template=<template> Template IRI or unambiguous local name
  -V, --version             Print version information and exit.
      --whole-model         Explicitly select the entire model
```

## generate

Asks the questions of one template and writes one document, or the structured result. `--model`,
`--template` and `--output` are needed. See [Generate a document](../guide/generate.md) and
[Review one project](../guide/reviews.md).

```text title="la-generate generate --help"
Usage: la-generate generate [-hV] [--allow-partial] [--json] [--whole-model]
                            [--assets=<stage>] [--cycle=<cycle>]
                            [--format=<format>] [--manifest=<manifest>]
                            [--meta=<meta>] --model=<file> -o=<output>
                            [--project=<project>] [--scope-file=<scopeFile>]
                            [--section=<section>] [--template=<template>]
                            [--param=name=IRI]...
Generate one deliverable from the local model and verified assets.
      --allow-partial       Allow a marked draft for known evidence gaps (exit
                              3)
      --assets=<stage>      Verified stage containing inventory.json and tree/
      --cycle=<cycle>       Review cycle IRI
      --format=<format>     Document format (markdown, html) or structured
                              result (json)
  -h, --help                Show this help message and exit.
      --json                Write the machine-readable report
      --manifest=<manifest> Metamodel IRI for a model lacking conformance
      --meta=<meta>         JSON with date (YYYY-MM-DD), author or version
      --model=<file>        Local RDF model file
  -o, --output=<output>     Destination document or JSON result
      --param=name=IRI      Repeat for distinct names. Use model=IRI to select
                              a model.
      --project=<project>   Project IRI
      --scope-file=<scopeFile>
                            Version 1 review index
      --section=<section>   Only this section order
      --template=<template> Template IRI or unambiguous local name
  -V, --version             Print version information and exit.
      --whole-model         Explicitly select the entire model
```

| Option | Notes |
| --- | --- |
| `--model` | One RDF file: Turtle, TriG, N-Quads or N-Triples. |
| `--template` | A full IRI, or a local name that only one template has. |
| `--format` | `markdown` (default), `html` or `json`. |
| `--output`, `-o` | The file to write. A refused run leaves an existing file as it was. |
| `--scope-file`, `--project`, `--cycle` | The review index and the review to issue. |
| `--whole-model` | With a review index: all facts of the model. |
| `--section` | One numbered section, as an excerpt. |
| `--param` | An input of the template, `name=IRI`. `model=IRI` chooses among several models. |
| `--meta` | JSON with `date` (`YYYY-MM-DD`), `author` and `version`. |
| `--allow-partial` | Write a marked draft where evidence is missing. Exit 3. |
| `--json` | Print the receipt on the standard output, or the refusal on the error stream. |
| `--assets` | A [stage](../guide/other-metamodels.md) of other definitions. |
| `--manifest` | The metamodel's IRI, for a model that does not state it. |

## render

Writes a saved result as Markdown or HTML, without the model.
See [Keep the result and write it again](../guide/saved-results.md).

```text title="la-generate render --help"
Usage: la-generate render [-hV] [--allow-partial] [--json] [--assets=<stage>]
                          [--format=<format>] -o=<output> --result=<result>
                          [--sha256=<digest>]
Write a saved structured result as Markdown or HTML, without the model.
      --allow-partial     Allow a marked draft from a partial result (exit 3)
      --assets=<stage>    Verified stage containing inventory.json and tree/,
                            if the result was generated with one
      --format=<format>   Document format: markdown (default) or html
  -h, --help              Show this help message and exit.
      --json              Write the machine-readable receipt
  -o, --output=<output>   Destination document
      --result=<result>   Structured result that generate wrote with --format
                            json
      --sha256=<digest>   SHA-256 of the result, from its receipt. Any other
                            file is refused.
  -V, --version           Print version information and exit.
```

## Without a command

Reads the template and the data from the files you name.
See [Explicit files or an endpoint](../authoring/explicit-files.md).

```text title="la-generate --help"
Usage: la-generate [-hV] [--debug] [--data-files=<dataFiles>]
                   [--endpoint=<endpoint>] [--format=<format>]
                   [--hbs=<hbsFile>] [--meta=<metaJson>] [-o=<output>]
                   [--output-dir=<outputDir>] [--params=<paramsJson>]
                   [--section=<sectionFilter>] [--template=<templateIri>]
                   [--template-file=<templateFile>]
                   [--template-id=<templateId>]
                   [--templates-dir=<templatesDir>] [--data=<data>]...
                   [--param=<param>]... [COMMAND]
Generate architecture deliverables from the Linked.Archi knowledge graph.
      --data=<data>       An RDF file to read: the model, its metamodel, the
                            question sets (Turtle, TriG, N-Quads, N-Triples).
                            Repeatable.
      --data-files=<dataFiles>
                          Comma-separated RDF files, as --data
      --debug             Enable debug output
      --endpoint=<endpoint>
                          SPARQL endpoint URL for querying model data
      --format=<format>   Output format: markdown (default), html, all, or the
                            d3 HTML demo for inline queries
  -h, --help              Show this help message and exit.
      --hbs=<hbsFile>     Handlebars template file to render (overrides the
                            declared layout)
      --meta=<metaJson>   JSON metadata override: {"author":"...","date":"..."}
  -o, --output=<output>   Output file path
      --output-dir=<outputDir>
                          Output directory (for --format all)
      --param=<param>     A value the deliverable is produced for, as name=IRI:
                            --param focus=https://... Repeatable.
      --params=<paramsJson>
                          JSON object of bindings for $name variables in
                            section queries.
      --section=<sectionFilter>
                          Generate only this section number (optional)
      --template=<templateIri>
                          Template IRI
      --template-file=<templateFile>
                          Local RDF file containing arch:DeliverableTemplate
                            definitions
      --template-id=<templateId>
                          Local name of the template (without namespace)
      --templates-dir=<templatesDir>
                          Local root for arch:templateResource layouts
  -V, --version           Print version information and exit.
Commands:
  list      Check deliverable readiness offline without executing document
              queries.
  inspect   Check deliverable readiness offline without executing document
              queries.
  generate  Generate one deliverable from the local model and verified assets.
  render    Write a saved structured result as Markdown or HTML, without the
              model.
```

## Exit codes

| Exit | Meaning |
| --- | --- |
| 0 | A complete document, or a report |
| 1 | Refused or failed. Nothing was written. |
| 2 | A wrong command line |
| 3 | A partial draft, with `--allow-partial` |
| 4 | Not supported |

See [Readiness, diagnostics and exit codes](diagnostics.md#exit-codes).
