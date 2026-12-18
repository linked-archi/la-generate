# Reviewing two projects in one architecture model

Checkout is designing a payment service and planning a rollout. Returns needs
the same service for refunds. The model keeps one Payment API, so that a change
in Checkout can be reviewed by Returns.

[Review one project](../../docs/guide/reviews.md) walks through this example:
inspecting the three reviews, a document for each cycle, what a review can
establish, completing the Returns review and maintaining the scope.

| File | Holds |
|---|---|
| [architecture.trig](architecture.trig) | The model: concepts, relationships, catalogues and views |
| [scopes.json](scopes.json) | The review index: each cycle with its project, owner, approver, catalogues and approved views |
| [scopes.schema.json](scopes.schema.json) | The JSON Schema of the index. The CLI also checks the entries against the model. |
| [landscape-views.trig](landscape-views.trig) | Six more views of the whole model. With them the Architecture Definition Document of the whole model is complete. They are approved for no cycle. |
| [returns-views.trig](returns-views.trig) | The six views that the Returns review lacks, each showing members of that review only |
| [scopes-returns-views.json](scopes-returns-views.json) | The index after the approver added those views to `r1`: the Returns review is complete |
| [decisions.trig](decisions.trig) | A decision record of the Returns project. With it the model also follows the [Architecture Decisions extension](../../docs/guide/other-metamodels.md#the-architecture-decisions-extension). No catalogue of a review lists it. |

| Project | Review | Changes | Read-only context | Evidence |
|---|---|---|---|---|
| Checkout | Design `c1` | Shop, Payment API, service link to Shop | None | `c1-view` |
| Checkout | Rollout `c2` | Receipts | Shop | `c2-view` |
| Returns | Refunds `r1` | Refunds, service link to Refunds | Payment API | `r1-view` |

From the distribution directory, with its `bin` on PATH:

```bash
la-generate list --model examples/reviews/architecture.trig --scope-file examples/reviews/scopes.json
```
