# Templates and formats

`list` reports this for your model. With the definitions in the distribution:

| Template | Markdown | HTML | JSON | Inputs |
| --- | --- | --- | --- | --- |
| Architecture Definition Document (ArchiMate 4.0, 3.2) | Yes | Yes | Yes | |
| Architecture Principles Document (ArchiMate 4.0, 3.2) | Yes | No | Yes | |
| Architecture Requirements Specification (ArchiMate 4.0, 3.2) | Yes | No | Yes | |
| Change Impact Assessment (ArchiMate 4.0, 3.2) | Yes | No | Yes | `--param focus=IRI`, and `from` and `to` plateaus |
| Architecture Overview Document (Core) | Yes | Yes | Yes | |
| Solution Design Document (Core) | Yes | Yes | Yes | |
| Change Impact Assessment (Core) | Yes | No | Yes | `--param focus=IRI` |

Two templates have the local name `ChangeImpactAssessment`. Give `--template` the full IRI of the
one you mean, as `list` prints it.

The [Architecture Decisions extension](../guide/other-metamodels.md#the-architecture-decisions-extension)
has no templates of its own. A model that follows it has the templates of its language and of Core.

A format that a template does not declare exits 4 and leaves an existing file as it was. No
template produces PDF, slides or a standalone diagram, whether it declares them or not.

## In a project review

A project review runs the published Core and ArchiMate questions that are approved for a
selection. The others are declared exclusions: reported as not asked with the reason, counted, and
no obstacle to a complete document. See
[what a review can establish](../guide/reviews.md#what-a-review-can-establish).

A template of another metamodel runs on the whole model, with
[`--assets`](../guide/other-metamodels.md).
