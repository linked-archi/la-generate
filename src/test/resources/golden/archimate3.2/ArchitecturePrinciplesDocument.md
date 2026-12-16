# Architecture Principles Document

*2026-10-30 · Draft · v1.0*

Documents the architecture principles, what motivates each, how they are made concrete as requirements, and how the strategy they serve is realized.

- **model:** Claims handling (`:model`)

## 1. Principles

Which principles govern the architecture, why, and which have been made concrete?

*Viewpoint:* Motivation Viewpoint · *Concerns:* Architecture policies, Motivation

**Views**

*No view in the model follows this viewpoint.*

### What motivates each principle, and what does it constrain?

Principles with the elements they relate to in either direction: the drivers and goals behind them, the requirements that realize them.

*One row per relationship between a principle and another element.*

| Principle | Direction | Predicate | Other | Other type |
| --- | --- | --- | --- | --- |
| Digital first | incoming | Realizes | Claims settled within 24h | Requirement |

> *Does not prove:* Compliance. A requirement realizing a principle states an intent, not that designs follow it.

### Which principles has no requirement made concrete?

Principles that no requirement or constraint realizes. A realization counts directly or as DR 2 derives it, through structural relationships in line.

**1 found** (Info) — Architecture policies.

*One row per principle no requirement realizes.*

| Principle |
| --- |
| Unbacked principle |

> *Does not prove:* That the principle is ignored. It may be applied by review rather than through stated requirements.

## 2. Strategy Alignment

Which capabilities does the strategy need, and is each one realized?

*Viewpoint:* Capability Map Viewpoint · *Concerns:* Architecture strategy, Strategy development

**Views**

*No view in the model follows this viewpoint.*

### What in the model belongs in a view of this viewpoint?

Elements whose type the viewpoint admits — a type it names or a specialisation of one — each with its outgoing relationships summarised. The viewpoint is the one statement of what a view or a deliverable section covers.

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Claims Management | Capability |  |  |
| Fraud Detection | Capability |  |  |
| Customer Insight | Strategic Capability |  |  |

> *Does not prove:* That the elements belong in one diagram. A viewpoint says what may appear, not what should be drawn together.

### What realizes each capability?

Capabilities with the behaviour, active structure or resources that realize them. A realization counts directly or as DR 2 derives it, through structural relationships in line.

*One row per capability and what realizes it; a capability nothing realizes appears once, with nothing beside it.*

| Capability | Realizer | Realizer type |
| --- | --- | --- |
| Claims Management | Claims Clerk | Business Role |
| Claims Management | Customer | Business Actor |
| Claims Management | Handle Claim | Business Process |
| Customer Insight |  |  |
| Fraud Detection |  |  |

> *Does not prove:* Maturity. That a capability is realized says it is delivered somehow, not how well.

### Which capabilities does nothing realize?

Capabilities realized neither directly nor through any capability they are composed of or aggregate. With the derivations loaded, a longer chain the valid rules derive counts too, as one hop.

**2 found** (Info) — Strategy development.

*One row per capability with no realization anywhere beneath it.*

| Capability |
| --- |
| Customer Insight |
| Fraud Detection |

> *Does not prove:* That the enterprise lacks the capability; only that the model does not say what delivers it.
