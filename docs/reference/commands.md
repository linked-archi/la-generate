# Commands and options

la-generate is called in one of these ways, which cannot be mixed.

| Call | Reads | Use it to |
| --- | --- | --- |
| `la-generate list`, `inspect`, `generate`, `render` | One model, and the verified definitions | Find out what a model supports and issue documents |
| `la-generate module check` | The folder of a module of your own, and the verified definitions | Check a module before you publish it |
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
                        [--module=FOLDER]... [--module-sha256=id=SHA256]...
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
      --module=FOLDER       A module of your own, its folder. Repeatable.
      --module-sha256=id=SHA256
                            Refuse the run unless the module has this digest.
                              Repeatable.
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
                           [--module=FOLDER]... [--module-sha256=id=SHA256]...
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
      --module=FOLDER       A module of your own, its folder. Repeatable.
      --module-sha256=id=SHA256
                            Refuse the run unless the module has this digest.
                              Repeatable.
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
                            [--module=FOLDER]... [--module-sha256=id=SHA256]...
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
      --module=FOLDER       A module of your own, its folder. Repeatable.
      --module-sha256=id=SHA256
                            Refuse the run unless the module has this digest.
                              Repeatable.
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
| `--module` | The folder of a [module of your own](#module-check). Its files are read only when the model conforms to a metamodel it defines. Also on `list`, `inspect` and `render`. |
| `--module-sha256` | `id=SHA256`: refuse the run unless that module has the digest `module check` printed. Also on `list`, `inspect` and `render`. |
| `--manifest` | The metamodel's IRI, for a model that does not state it. |

## render

Writes a saved result as Markdown or HTML, without the model.
See [Keep the result and write it again](../guide/saved-results.md).

```text title="la-generate render --help"
Usage: la-generate render [-hV] [--allow-partial] [--json] [--assets=<stage>]
                          [--format=<format>] -o=<output> --result=<result>
                          [--sha256=<digest>] [--module=FOLDER]...
                          [--module-sha256=id=SHA256]...
Write a saved structured result as Markdown or HTML, without the model.
      --allow-partial     Allow a marked draft from a partial result (exit 3)
      --assets=<stage>    Verified stage containing inventory.json and tree/,
                            if the result was generated with one
      --format=<format>   Document format: markdown (default) or html
  -h, --help              Show this help message and exit.
      --json              Write the machine-readable receipt
      --module=FOLDER     A module of your own the result was generated with,
                            its folder. Repeatable.
      --module-sha256=id=SHA256
                          Refuse the run unless the module has this digest.
                            Repeatable.
  -o, --output=<output>   Destination document
      --result=<result>   Structured result that generate wrote with --format
                            json
      --sha256=<digest>   SHA-256 of the result, from its receipt. Any other
                            file is refused.
  -V, --version           Print version information and exit.
```

## module check

Checks the folder of a module of your own as a run would read it, without a model, and prints its
files and the digest to publish with it. It writes nothing. See
[Release your own module](../authoring/modules.md).

```text title="la-generate module check --help"
Usage: la-generate module check [-hV] [--json] [--assets=<stage>]
                                [--module=FOLDER]... FOLDER
Check a module's folder as a run would read it, without a model. Print its
files and the digest to publish.
      FOLDER             The module's folder, which holds its module.json
      --assets=<stage>   Verified stage containing inventory.json and tree/
  -h, --help             Show this help message and exit.
      --json             Write the machine-readable report
      --module=FOLDER    Another module this one requires, its folder.
                           Repeatable.
  -V, --version          Print version information and exit.
```

A module is a folder with a `module.json`, the Turtle files its `assets` name and the layouts
(`.hbs`) under it. Other files of the folder, a README or a hidden file, are not the module's.
Give the module to `list`, `inspect`, `generate` and `render` with `--module`, and with
`--module` to `module check` any other module it requires.

| Field of `module.json` | Holds |
| --- | --- |
| `id` | The module's name: letters, digits, `.`, `_` and `-`. Not `meta-…`, which names Meta's modules. |
| `version` | The module's version, such as `1.0.0`: letters, digits, `.`, `_` and `-` |
| `requires` | The Meta modules it builds on, by id, such as `meta-archimate` |
| `assets` | Each Turtle file, as `file`, with the `namespace` it describes. One of them is the manifest, a file ending in `-metamodel.ttl`. |
| `review` | The module's own questions, as `questions`, and the SHA-256 of inline SELECTs, as `selects`, that a project review may ask |

The check refuses a module that describes an IRI outside its namespaces, or any in
`https://meta.linked.archi/`, a file that is missing, hidden, a link or outside the folder, and
what a run would refuse in its templates, questions and layouts. What depends on a model, its
members, views and the values of parameters, is left to the run.

The listing has one line for each file, `<sha256>  <path>`, sorted by path. The module's digest is
the SHA-256 of the listing, so it can be computed again without la-generate (with `shasum -a 256`
in place of `sha256sum` on macOS):

```sh
cd acme-services
sha256sum module.json *.ttl layouts/*.hbs | LC_ALL=C sort -k 2 | sha256sum
```

A run that reads a module names it in the issue block, after the Assets line, as
``- Module acme-services 1.0.0 `<digest>` ``, and its digest is part of the request ID: another
version, or the same version with one file changed, is another request. A module given that the
model does not use is not named and changes nothing. A saved result records the modules it read
under `inspection.modules`, and `render` refuses it unless each is given with the same digest.

In a project review, a module's `review` lets the review ask the module's own questions it names,
and the inline SELECTs it names in the module's own templates. Without it they are not asked, as a
question that needs a whole-model review. Once a module's approval let a review ask something, the
issue block names whose approvals did, as `- Review approvals: distribution, acme-services 1.0.0`,
and the receipt lists them as `reviewApprovals`.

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
  module    Work with a module of an organization's own.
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
