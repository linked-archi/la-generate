# Review one project

Several projects change one architecture model at the same time. A review issues a document for one
of them: it reads only that project's changes, its read-only context and the views approved for it,
and says so.

The example in `examples/reviews/` has two projects. Checkout is designing a payment service and
planning a rollout. Returns needs the same service for refunds. The model keeps one Payment API, so
that a change in Checkout can be reviewed by Returns.

| File | Holds |
| --- | --- |
| `architecture.trig` | The model: concepts, relationships, catalogues and views |
| `scopes.json` | The review index: each cycle with its project, owner, approver, catalogues and approved views |
| `scopes.schema.json` | The JSON Schema of the index. The tool also checks the entries against the model. |
| `landscape-views.trig` | Six more views of the whole model, for a landscape document |
| `returns-views.trig`, `scopes-returns-views.json` | The six views that Returns lacks, and the index after their approval |
| `decisions.trig` | A decision record, for [a model with decisions](other-metamodels.md#the-architecture-decisions-extension). No review lists it. |

| Project | Review | Changes | Read-only context | Evidence |
| --- | --- | --- | --- | --- |
| Checkout | Design `c1` | Shop, Payment API, service link to Shop | None | `c1-view` |
| Checkout | Rollout `c2` | Receipts | Shop | `c2-view` |
| Returns | Refunds `r1` | Refunds, service link to Refunds | Payment API | `r1-view` |

The examples run in the unpacked distribution.

## Inspect the reviews

```bash
base=https://example.org/retail
la-generate list --model examples/reviews/architecture.trig \
  --scope-file examples/reviews/scopes.json
for pair in checkout/c1 checkout/c2 returns/r1
do
  la-generate inspect --model examples/reviews/architecture.trig \
    --scope-file examples/reviews/scopes.json \
    --project "$base/${pair%/*}" --cycle "$base/${pair#*/}" \
    --template ArchitectureDefinitionDocument --format html
done
```

The list names two changes that another cycle has to look at, as `consumer-review` lines. Each
inspection shows one Layered view and six viewpoints without one.

With the index, `list --project IRI` narrows the cycles. A template shows `selection-required` until
a cycle or the whole model is selected. `inspect` and `generate` need both `--project` and
`--cycle`, or `--whole-model`. Add `--json` for a machine-readable report.

## A document for each cycle

Each Architecture Definition Document is a partial draft here, because each cycle has approved one
of the seven views the template presents. Ask for the draft, and check for exit 3 so that a failure
is not taken for one.

```bash
mkdir -p out
for pair in checkout/c1 checkout/c2 returns/r1
do
  cycle="${pair#*/}"
  code=0
  la-generate generate --model examples/reviews/architecture.trig \
    --scope-file examples/reviews/scopes.json \
    --project "$base/${pair%/*}" --cycle "$base/$cycle" \
    --template ArchitectureDefinitionDocument --allow-partial \
    --meta '{"date":"2026-12-16"}' --format html --output "out/$cycle.html" || code=$?
  test "$code" -eq 3
  test -s "out/$cycle.html"
done
```

The Returns document shows Refunds and Payment API. Shop belongs to another decision and is not in
it. The Checkout rollout shows Shop and Receipts, and no Payment API. The same selection holds for
every question, label and view. A question that counts what Payment API serves finds one target for
`c1`, none for `c2` and one for `r1`. A `--whole-model` run, authorised separately, finds both.

## One complete section

A section is complete when it has the evidence it needs. Section 5 asks two questions about the
domains and what connects them, and a review can ask both.

```bash
la-generate generate --model examples/reviews/architecture.trig \
  --scope-file examples/reviews/scopes.json \
  --project "$base/returns" --cycle "$base/r1" --section 5 \
  --template ArchitectureDefinitionDocument --format json --output out/r1-section5.json
```

## What a review can establish

A review reads the selected types, labels and model membership, the membership of its approved
views and their viewpoints. A relationship counts only when it is selected itself and has both its
ends, its direct statement and the qualified link its metamodel declares. Selecting both ends alone
grants no link. A relationship that is ambiguous, derived or part of a mixed or nested diagram needs
a separate review. A derived relationship is one a rule derived: it has a derivation certainty, or is
kept in a derived graph. Its edit or its sources recorded with PROV, as la-gram, a converter or an
agent record them, do not make a relationship derived. Notes, images, layout data, other links and
blank-node attachments are left out.

With the ArchiMate 4.0 Architecture Definition Document, a review asks 11 of the 21 questions:
the scope of each viewpoint, responsibilities, application dependencies, data access, the count by
domain, links across domains and the deliverables of work packages. The other ten are checks that
could miss a dependency or a finding outside the selection, such as an application without
technology or an element in no view. A selection cannot show that something is absent from the
whole model, so no project review asks them.

They are **declared exclusions**:

- the document gives their number in its first lines;
- each is listed in its section as not asked, with the reason;
- `inspect` lists each as "Not asked in a project review", and with `--json` as a `query-policy`
  diagnostic in the state `excluded`.

They do not make the document a draft. Ask them in a landscape review of the whole model, with its
own authority, and keep its results apart.

## Complete a review

The document of a review is complete when each viewpoint the template presents has an approved
view. Returns has approved its Layered view. Its owner draws the other six, its approver adds them
to the cycle, and the same command issues a complete document without `--allow-partial`.

`returns-views.trig` holds the six views. They show members of the Returns review only: a view of
another cycle's members would be refused as mixed evidence. Nothing changes in the organisation or
the hosting, so those two views are empty and say so in their names. The template still presents
their viewpoints. `scopes-returns-views.json` lists the seven views for `r1`.

```bash
cat examples/reviews/architecture.trig examples/reviews/returns-views.trig > out/returns.trig
la-generate inspect --model out/returns.trig \
  --scope-file examples/reviews/scopes-returns-views.json \
  --project "$base/returns" --cycle "$base/r1" --template ArchitectureDefinitionDocument
la-generate generate --model out/returns.trig \
  --scope-file examples/reviews/scopes-returns-views.json \
  --project "$base/returns" --cycle "$base/r1" \
  --template ArchitectureDefinitionDocument --meta '{"date":"2026-12-16"}' \
  --format html --output out/r1-complete.html
```

The inspection shows the template as `ready`, with the ten questions listed as not asked in a
project review. The document opens with "Complete" and states that a project review never asks 10
of the 21 questions below. Take one view out of the index and the review is a draft again, with
that viewpoint as its one gap.

## Maintain the scope

1. **Identify the decision.** Use a stable project IRI and a separate cycle IRI for each review.
   The example uses an ArchiMate `WorkPackage` of the model as the project, which works for 3.2 and
   4.0. Record who prepares the review and who can approve it.
2. **Select the members.** The owner keeps an `arch:Catalog` of the changes and, where needed,
   another for the dependencies. Link concepts and relationships to it directly with `arch:inView`.
   Keep each member in one role for each cycle. Include both ends of every selected relationship:
   `r1` needs Payment API in its context to explain its link to Refunds. A catalogue follows no
   viewpoint: it is a list of what the review covers, not a view drawn to answer one viewpoint's
   concerns. The core shapes warn about every view without a viewpoint, so a model with review
   catalogues has one warning for each of them. Leave it: a viewpoint given only to silence it would
   let the catalogue pass for a view of that viewpoint.
3. **Choose the evidence.** Approve specific views for each decision. Split a diagram that shows
   unrelated work. A view can serve two reviews if its members fit both. Tags and folders help to
   find candidates, and neither they nor another view add members to a review.
4. **Review the overlaps.** Run `list` after a change of membership. A `consumer-review` line asks
   the Checkout rollout to look at Shop, and Returns to look at Payment API, when the Checkout
   design changes them. If two cycles change the same resource, `joint-decision` asks both owners
   to agree and to record the decision before approval.
5. **Record the baseline.** Keep the exact model and index with the JSON inspection and the
   revisions of the definitions. On a later inspection compare `membershipHash` and `evidenceHash`:
   the first covers roles and members, the second views, their members and viewpoints. Keep the
   digest of the model too, since a label can change without changing either. Record the approval
   separately, and start a new review for later revisions.

## Who can read what

The tool assumes that whoever runs it may read the files it is given: the whole model and the whole
index, other owners and their dependencies included. It enforces no permissions. Keep review reports
and their inputs with the people allowed to see them, and read the labels and roles before sharing
a document.

A run with [explicit files or an endpoint](../authoring/explicit-files.md) reads all the data it is
given and knows no review.
