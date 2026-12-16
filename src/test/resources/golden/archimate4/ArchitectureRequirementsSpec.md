# Architecture Requirements Specification

*2026-10-30 · Draft · v1.0*

Documents who the architecture is for, what they want to achieve, and the requirements that follow — and whether each requirement is traced to the design that meets it.

- **model:** Claims handling (`:model`)

## 1. Stakeholders and Drivers

Who has a stake, and what drives and concerns them?

*Viewpoint:* Stakeholder Viewpoint · *Concerns:* Architecture mission, Motivation

**Views**

*No view in the model follows this viewpoint.*

### What in the model belongs in a view of this ArchiMate viewpoint?

What belongs in a view of an ArchiMate 4.0 viewpoint. ArchiMate 4.0 places process, function, service, event and role in a common domain, and viewpoints such as the Technology Viewpoint admit them; listed whenever their type is admitted, every business process would belong in a technology view. An element of the common domain therefore belongs when a relationship connects it, in either direction, to an element of a domain-specific type the same viewpoint admits; every other element belongs when the viewpoint admits its type.

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Faster claims | Goal |  |  |
| CEO | Stakeholder |  | Influence → Faster claims |

> *Does not prove:* That an element of the common domain left out is irrelevant to the viewpoint; only that nothing of a domain-specific type the viewpoint admits is related to it.

### What do stakeholders care about?

Stakeholders and the motivation elements (drivers, assessments, goals, outcomes, principles, requirements, values, meanings) they are related to, in either direction.

*One row per relationship between a stakeholder and a motivation element.*

| Stakeholder | Direction | Predicate | Motivation | Motivation type |
| --- | --- | --- | --- | --- |
| CEO | outgoing | Influences | Faster claims | Goal |

> *Does not prove:* Priority. That a stakeholder is associated with a goal does not rank it among their concerns.

## 2. Goals and Outcomes

What do we want to achieve, and how do goals refine into outcomes and requirements?

*Viewpoint:* Goal Realization Viewpoint · *Concerns:* Architecture strategy

**Views**

*No view in the model follows this viewpoint.*

### What in the model belongs in a view of this ArchiMate viewpoint?

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Faster claims | Goal |  |  |
| Digital first | Principle |  |  |
| Unbacked principle | Principle |  |  |
| Claims settled within 24h | Requirement |  | Realization → Faster claims; Realization → Digital first |
| Unrealized requirement | Requirement |  |  |
| Keep claims for ten years | Regulatory Requirement |  |  |

> *Does not prove:* That an element of the common domain left out is irrelevant to the viewpoint; only that nothing of a domain-specific type the viewpoint admits is related to it.

## 3. Requirements and their Realization

Which requirements are there, what meets each one, and which are not yet met by any design element?

*Viewpoint:* Requirements Realization Viewpoint · *Concerns:* Architecture tactics, Completeness

**Views**

*No view in the model follows this viewpoint.*

### How does each requirement trace to goals and to the elements that realize it?

Requirements with what realizes them, below, and the goals, outcomes and principles they realize or influence, above, as a list of links. With the derivations loaded, a longer chain the valid rules derive counts too, as one hop.

*One row per traced link: the requirement, the direction, the predicate and the element at the other end.*

| Requirement | Direction | Predicate | Other | Other type |
| --- | --- | --- | --- | --- |
| Claims settled within 24h | contributes to | Realizes | Digital first | Principle |
| Claims settled within 24h | contributes to | Realizes | Faster claims | Goal |
| Claims settled within 24h | realised by | Realizes | Handle Claim | Process |

> *Does not prove:* Verification. A realization relationship is a design claim; it does not show the requirement is met.

### Which requirements does no architecture element realize?

Requirements that no element outside the motivation domain realizes: realization by another motivation element does not count. A realization counts directly or as DR 2 derives it, through structural relationships in line.

**2 found** (Warning) — Architecture tactics.

*One row per requirement without a realizing design element.*

| Requirement |
| --- |
| Keep claims for ten years |
| Unrealized requirement |

> *Does not prove:* That the requirement is unmet; only that the model does not show what meets it.
