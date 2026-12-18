# la-generate

la-generate writes architecture documents from an RDF architecture model: Markdown, HTML and a
structured JSON result. A deliverable template describes the sections in reading order. Each
section can ask model questions, list the views that follow a viewpoint, run an inline SPARQL
query or present a narrative. Handlebars layouts turn the results into a document.

It is a command-line tool that runs on Java, offline. The distribution holds the Linked.Archi Core
and ArchiMate 3.2 and 4.0 definitions: their deliverable templates, viewpoints and questions. It
also holds the Architecture Decisions extension, for a model that keeps decision records.

## How it works

```text
  deliverable template            question sets            model + metamodel
  (sections, concerns,            (arch:ModelQuestion)     (Turtle, TriG, N-Quads)
   sectionAsks, parameters)               │                        │
           │                              ▼                        ▼
           └──────────────►  pre-bind ?model, ?viewpoint, parameters with VALUES
                             probe for the metamodel each question reads
                             ask in order · report what cannot be asked
                                          │
                                          ▼
                             JSON context ──► Handlebars layout ──► .md / .html
```

The model says which metamodel it conforms to. That metamodel names its deliverable templates, and
a template names the questions of each section. Nothing about what a document says is written in
the generator: the template, the questions and the layout are data.

## What a document tells you

- **Every section answers the concerns it names.** A finding question with no answers reads
  "None found". A question that cannot be asked is reported with the reason, never left out.
- **What it was made from.** A document opens with its state, the digest of the model file, the
  template, the selection, the digest of the definitions and the identifier of the request. The same
  request gives the same bytes.
- **Complete or a draft.** A document is complete when each viewpoint its template requires has a
  view. Otherwise it is refused, or written as a marked partial draft when you ask for one.
- **One project at a time.** A review of one project reads only that project's changes, its
  read-only context and its approved views. What such a review cannot establish is stated in the
  document and counted.

## Where to start

| To | Read |
| --- | --- |
| Install the tool | [Install](install.md) |
| Produce a document from the bundled example | [Your first document](first-document.md) |
| See which documents your model supports | [Find a template](guide/templates.md) |
| Generate from your own model | [Generate a document](guide/generate.md) |
| Issue a document for one project of a shared model | [Review one project](guide/reviews.md) |
| Understand the block at the top of a document | [Read an issued document](guide/issued-document.md) |
| Keep the answers and write them as Markdown or HTML later | [Keep the result and write it again](guide/saved-results.md) |
| Call it from a script or a CI job | [Run it in a pipeline](guide/automation.md) |
| Write a template or a layout of your own | [Deliverables that ask questions](authoring/questions.md) |
| Look up an option, an exit code or a limit | [Commands and options](reference/commands.md) |

## Where models come from

la-generate reads RDF as the Linked.Archi tools write it. A model drawn in
[la-gram](https://app.linked.archi/la-gram/) or converted from an ArchiMate exchange file with the
[Linked.Archi converters](https://linked-archi.github.io/converters/) can be given to it as it is.
The metamodels, their viewpoints and their questions are published at
[meta.linked.archi](https://meta.linked.archi/).
