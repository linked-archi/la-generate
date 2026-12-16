# Change Impact Assessment (ArchiMate 3.2)

*2026-10-30 · Draft · v1.0*

Assesses a proposed change to one element: what depends on it, which views must be updated, and — where baseline and target plateaus are given — what the change adds and removes.

- **model:** Claims handling (`:model`)
- **focus:** CRM (`:crm`)
- **from:** Baseline (`:plateauA`)
- **to:** Target (`:plateauB`)

## 1. What Depends on the Element

What is related to the element, and what is affected if it changes?

*Viewpoint:* Layered Viewpoint · *Concerns:* Dependencies, Impact of change

**Views**

*No view in the model follows this viewpoint.*

### What is this element directly related to?

Every relationship that starts or ends at the element, read from its direct triple: a predicate a loaded metamodel declares the unqualified form of a relationship type.

*One row per relationship: its direction seen from the element, its type and the concept at its other end.*

| Direction | Relationship type | Other |
| --- | --- | --- |
| incoming | Aggregation | Baseline |
| incoming | Aggregation | Target |
| incoming | Realization | Upgraded CRM |
| incoming | Serving | Application Server |
| outgoing | Access | Customer Data |
| outgoing | Access | Policy Data |
| outgoing | Assignment | Customer Management |

> *Does not prove:* A runtime dependency. A modelled relationship is a statement someone made, not an observed call.

### What is affected if this element changes?

Everything that depends on the element, transitively, by ArchiMate's dependency relationships: what it serves, realizes or is assigned to, and what accesses it.

*One row per element that depends on the element, directly or through others.*

| Impacted | Type |
| --- | --- |
| Policy Administration | Application Component |
| Customer Management | Application Function |
| Customer Lookup | Application Service |

> *Does not prove:* That each is broken by the change. Dynamic relationships (flow, triggering) and structure (composition, aggregation) are not followed, and a dependency may tolerate the change.

## 2. Views to Update

Which views present the element and will need revising?

*Concerns:* Governance

### Which views show this element?

The views that present the element, with their viewpoints.

*None in this model.*

> *Does not prove:* That a view not listed leaves it out on purpose: a view drawn without arch:inView may still place it.

## 3. Baseline to Target

What does the target add and remove against the baseline?

*Viewpoint:* Migration Viewpoint · *Concerns:* History of models

**Views**

*No view in the model follows this viewpoint.*

### What changes between these two plateaus?

Elements a later plateau aggregates or is composed of that an earlier one is not (added), and the reverse (removed).

*One row per element added or removed.*

| Change | Element | Type |
| --- | --- | --- |
| added | Claims Portal | Application Component |
| removed | Policy Administration | Application Component |

> *Does not prove:* The migration path. The difference is the gap; the work packages that close it are another question.
