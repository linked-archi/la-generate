# Deliverables that ask questions

A deliverable template is RDF: an `arch:DeliverableTemplate` with its sections in order. A section
names the viewpoint it presents and the questions it asks. The questions are `arch:ModelQuestion`
individuals, published with a metamodel. Nothing about a document is written in the generator, so a
new document needs no change to it.

This page says how a template's questions are asked. [Section queries and layouts](layouts.md) says
how the answers become a document.

## Parameters

Each `arch:templateParameter` binds the variable named by the local name of its `sh:path`:
`arch:focus` binds `?focus`. A value is given with `--param name=IRI` and has to occur in the data.
A required parameter without a value stops the run.

`?model` is the exception: when the data holds exactly one `arch:Model`, that is the model.

When no element is `arch:inModel` the model, the questions restricted to it are reported as not
asked, not answered "none found". A model that states its members with `dcterms:isPartOf` needs
converting again.

## Asking

For each question that a section asks, in the order of its list:

1. Its parameters are bound: `?viewpoint` with the section's `arch:sectionViewpoint`, the others
   with the template's values. They are written as `VALUES ?var { <iri> }` at the start of the
   outermost `WHERE` group, exactly as la-gram, linked-archi-query and the question check of the
   metamodels send them.
2. A question that declares `arch:ModelAndMetamodelDataset` is probed for the ontologies it names
   with `arch:requiresMetamodel`, for the viewpoint catalogue and for the relationship classes it
   reads. Without them it would answer wrongly instead of failing, so it is reported as not asked,
   naming the Turtle to load.
3. With [explicit files](explicit-files.md) it runs with a `LIMIT` of one more than its
   `arch:defaultLimit`, so that an answer that was cut off says so.

A required parameter left without a value, and a question that is in none of the loaded question
sets, are likewise reported as not asked.

A question's text is never edited beyond the `VALUES` and the `LIMIT`. A wrong answer is corrected
in the question set, not worked around in the generator.

## What a document says for each outcome

| Outcome | In the document | `status` in the layout context |
| --- | --- | --- |
| Rows | The answer as a table | `answered` |
| A finding question without rows | "None found", with the concerns it checks | `none-found` |
| Another question without rows | "None in this model" or "None in this review" | `empty` |
| The question could not be asked | "Not asked", with the reason | `not-asked` |

## Views

Each section lists the views that follow its viewpoint, with the elements each shows. A section
that asks no question presents its viewpoint's views alone. A viewpoint without a view is a gap:
the document is then a draft, or refused.

## The bundled layouts

The bundled Markdown and HTML layouts, `questions.hbs` and `questions-html.hbs`, show the question,
its answer or the reason it could not be asked, and what the answer does not prove. A later
occurrence of the same question leaves out the description and names the section that gave it.

A template can declare a layout of its own. See [layout lookup](layouts.md#layout-lookup) and
[the context of a question](layouts.md#the-context-of-a-section-that-asks-questions).
