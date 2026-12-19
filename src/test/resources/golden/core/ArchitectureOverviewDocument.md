# Architecture Overview Document

*2026-10-30 · Draft · v1.0*

A high-level architecture document providing stakeholders with an overview of the architecture landscape, component inventory, dependencies, and standards compliance. Suitable for governance reviews and onboarding.

- **model:** Claims handling (`:model`)

## 1. Architecture Landscape

What does the architecture consist of, and what of it is baseline, target or awaiting approval?

*Viewpoint:* Landscape Overview · *Concerns:* Evolution, Structure

**Views**

*No view in the model follows this viewpoint.*

### What does the model contain?

The model's elements, relationships and views, counted by type.

*One row per type: its kind (element, relationship, view) and how many of the model's concepts are of it.*

| Kind | Type | Count |
| --- | --- | --- |
| element | Application Component | 5 |
| element | Business Actor | 2 |
| element | Capability | 2 |
| element | Plateau | 2 |
| element | Principle | 2 |
| element | Process | 2 |
| element | Requirement | 2 |
| element | Role | 2 |
| element | Service | 2 |
| element | Data Object | 1 |
| element | Deliverable | 1 |
| element | Goal | 1 |
| element | Node | 1 |
| element | Stakeholder | 1 |
| element | Work Package | 1 |
| element | Cloud Server | 1 |
| element | Regulatory Requirement | 1 |
| element | Strategic Capability | 1 |
| relationship | Realization | 7 |
| relationship | Aggregation | 4 |
| relationship | Serving | 4 |
| relationship | Assignment | 3 |
| relationship | Influence | 1 |
| relationship | Read Access | 1 |
| view | Diagram | 3 |

> *Does not prove:* That the model is complete. The counts describe what was modelled, not what exists in the enterprise.

### What is baseline, target or still awaiting approval?

Concepts with an architecture state (baseline, target, transitional) or an approval state (proposed, approved). A concept that states no approval of its own has its model's.

*One row per concept with either state: its own, or for approval its model's. approvalFrom is the concept or the model the approval is stated on. Concepts that state either themselves come first.*

| Element | Type | State | Approval | Approval from |
| --- | --- | --- | --- | --- |
| Claims Portal | Application Component | Target | Proposed | Claims Portal |
| Baseline → CRM | Aggregation |  | Approved | Claims handling |
| Baseline → Policy Administration | Aggregation |  | Approved | Claims handling |
| Target → CRM | Aggregation |  | Approved | Claims handling |
| Target → Claims Portal | Aggregation |  | Approved | Claims handling |
| Broker Portal | Application Component |  | Approved | Claims handling |
| CRM | Application Component |  | Approved | Claims handling |
| Policy Administration | Application Component |  | Approved | Claims handling |
| crm | Application Component |  | Approved | Claims handling |
| Claims Clerk → Handle Claim | Assignment |  | Approved | Claims handling |
| Customer → Claims Clerk | Assignment |  | Approved | Claims handling |
| Bank → Bank | Assignment |  | Approved | Claims handling |
| Bank | Business Actor |  | Approved | Claims handling |
| Customer | Business Actor |  | Approved | Claims handling |
| Claims Management | Capability |  | Approved | Claims handling |
| Fraud Detection | Capability |  | Approved | Claims handling |
| Customer Data | Data Object |  | Approved | Claims handling |
| Upgraded CRM | Deliverable |  | Approved | Claims handling |
| Faster claims | Goal |  | Approved | Claims handling |
| CEO → Faster claims | Influence |  | Approved | Claims handling |
| Application Server | Node |  | Approved | Claims handling |
| Baseline | Plateau |  | Approved | Claims handling |
| Target | Plateau |  | Approved | Claims handling |
| Digital first | Principle |  | Approved | Claims handling |
| Unbacked principle | Principle |  | Approved | Claims handling |
| Handle Claim | Process |  | Approved | Claims handling |
| Register Claim | Process |  | Approved | Claims handling |
| CRM → Customer Data | Read Access |  | Approved | Claims handling |
| Claims settled within 24h → Digital first | Realization |  | Approved | Claims handling |
| Handle Claim → Claims Management | Realization |  | Approved | Claims handling |
| CRM upgrade → Upgraded CRM | Realization |  | Approved | Claims handling |
| Upgraded CRM → CRM | Realization |  | Approved | Claims handling |
| Handle Claim → Claim Service | Realization |  | Approved | Claims handling |
| Handle Claim → Claims settled within 24h | Realization |  | Approved | Claims handling |
| Claims settled within 24h → Faster claims | Realization |  | Approved | Claims handling |
| Claims settled within 24h | Requirement |  | Approved | Claims handling |
| Unrealized requirement | Requirement |  | Approved | Claims handling |
| Bank | Role |  | Approved | Claims handling |
| Claims Clerk | Role |  | Approved | Claims handling |
| Claim Service | Service |  | Approved | Claims handling |
| Orphan Service | Service |  | Approved | Claims handling |
| Cloud Server 1 → Broker Portal | Serving |  | Approved | Claims handling |
| Claim Service → Customer | Serving |  | Approved | Claims handling |
| Application Server → CRM | Serving |  | Approved | Claims handling |
| CRM → Policy Administration | Serving |  | Approved | Claims handling |
| CEO | Stakeholder |  | Approved | Claims handling |
| CRM upgrade | Work Package |  | Approved | Claims handling |
| Hosting | Diagram |  | Approved | Claims handling |
| Legacy | Diagram |  | Approved | Claims handling |
| Organisation | Diagram |  | Approved | Claims handling |
| Cloud Server 1 | Cloud Server |  | Approved | Claims handling |
| Keep claims for ten years | Regulatory Requirement |  | Approved | Claims handling |
| Customer Insight | Strategic Capability |  | Approved | Claims handling |

> *Does not prove:* That a concept without a state is current: an unstated state is unknown. That an approved concept may be used: approval endorses what the model states, not the thing.

## 2. Stakeholder Analysis

Who are the stakeholders, and which views address their concerns?

*Viewpoint:* Stakeholder Map · *Concerns:* Stakeholder Interests

**Views**

*No view in the model follows this viewpoint.*

## 3. Component Inventory

Is every component defined, and named once?

*Viewpoint:* Component Catalog · *Concerns:* Quality, Structure

**Views**

*No view in the model follows this viewpoint.*

### Which elements have no definition?

Elements, of one type or of any, with no skos:definition.

**29 found** (Info) — Quality.

*One row per element without a definition.*

| Element | Type |
| --- | --- |
| Broker Portal | Application Component |
| CRM | Application Component |
| Claims Portal | Application Component |
| Policy Administration | Application Component |
| crm | Application Component |
| Bank | Business Actor |
| Customer | Business Actor |
| Claims Management | Capability |
| Fraud Detection | Capability |
| Customer Data | Data Object |
| Upgraded CRM | Deliverable |
| Faster claims | Goal |
| Application Server | Node |
| Baseline | Plateau |
| Target | Plateau |
| Digital first | Principle |
| Unbacked principle | Principle |
| Register Claim | Process |
| Claims settled within 24h | Requirement |
| Unrealized requirement | Requirement |
| Bank | Role |
| Claims Clerk | Role |
| Claim Service | Service |
| Orphan Service | Service |
| CEO | Stakeholder |
| CRM upgrade | Work Package |
| Cloud Server 1 | Cloud Server |
| Keep claims for ten years | Regulatory Requirement |
| Customer Insight | Strategic Capability |

> *Does not prove:* That the element is unclear to its readers. A self-explanatory name may need no definition.

### Which elements share a name with another of the same type?

Elements whose name, compared without regard to case, another element of the same most specific type also has, in any loaded model.

**2 found** (Warning) — Quality.

*One row per element in a collision, with how many elements share the name.*

| Element | Type | Shared by |
| --- | --- | --- |
| CRM | Application Component | 2 |
| crm | Application Component | 2 |

> *Does not prove:* That they are the same thing. A shared name makes two elements candidates for a person to compare, never a merge.

## 4. Dependency Analysis

Does every element take part in the architecture's dependencies?

*Viewpoint:* Dependency Matrix · *Concerns:* Dependencies, Quality

**Views**

*No view in the model follows this viewpoint.*

### Which elements take part in no relationship?

Elements that are neither the source nor the target of any relationship.

**8 found** (Info) — Quality.

*One row per unconnected element.*

| Element | Type |
| --- | --- |
| crm | Application Component |
| Fraud Detection | Capability |
| Unbacked principle | Principle |
| Register Claim | Process |
| Unrealized requirement | Requirement |
| Orphan Service | Service |
| Keep claims for ten years | Regulatory Requirement |
| Customer Insight | Strategic Capability |

> *Does not prove:* That the element is unused or safe to delete. It may be context drawn on a diagram, or its relationships may be in a model that is not loaded.

## 5. Standards Compliance

Does the description follow defined viewpoints, present every element, and keep its relationships whole?

*Viewpoint:* Standards Compliance · *Concerns:* Governance, Quality

**Views**

*No view in the model follows this viewpoint.*

### Which views follow a viewpoint the loaded metamodels do not define?

Views whose arch:viewConformsToViewpoint names a resource nothing loaded defines — a misspelt or outdated viewpoint IRI, or a metamodel that is not loaded. Their conformance cannot be judged.

**1 found** (Warning) — Governance, Quality.

*One row per view, with the viewpoint it names.*

| View | Viewpoint |
| --- | --- |
| Legacy | am4vp:LegacyOrganizationViewpoint |

> *Does not prove:* That the viewpoint does not exist: it may be defined in a metamodel that is not loaded.

### Which elements appear in no view?

Elements of the model that no diagram, catalogue or matrix presents.

**25 found** (Info) — Quality.

*One row per element without arch:inView.*

| Element | Type |
| --- | --- |
| Broker Portal | Application Component |
| CRM | Application Component |
| Claims Portal | Application Component |
| Policy Administration | Application Component |
| crm | Application Component |
| Claims Management | Capability |
| Fraud Detection | Capability |
| Customer Data | Data Object |
| Upgraded CRM | Deliverable |
| Faster claims | Goal |
| Baseline | Plateau |
| Target | Plateau |
| Digital first | Principle |
| Unbacked principle | Principle |
| Handle Claim | Process |
| Register Claim | Process |
| Claims settled within 24h | Requirement |
| Unrealized requirement | Requirement |
| Bank | Role |
| Claim Service | Service |
| Orphan Service | Service |
| CEO | Stakeholder |
| CRM upgrade | Work Package |
| Keep claims for ten years | Regulatory Requirement |
| Customer Insight | Strategic Capability |

> *Does not prove:* That the element is irrelevant. Much of a model is only ever queried; this matters where a deliverable is read as complete.

### Which relationships are out of step with their direct triple?

Qualified relationships whose type has an unqualified form (arch:unqualifiedForm) but whose rdf:reifies triple term is missing or names other ends, or whose direct triple is not asserted though a qualified predicate leads to them. A proposition is not in error: a resource that reifies its triple without asserting it, and that nothing leads to, as a potential derivation is until it is confirmed. Needs RDF 1.2 triple terms.

**1 found** (Violation) — Quality.

*One row per relationship in error, with what is wrong.*

| Relationship | Type | Source | Target | Problem |
| --- | --- | --- | --- | --- |
| Application Server → CRM | Serving | Application Server | CRM | no rdf:reifies |

> *Does not prove:* That a query over the direct triples is wrong everywhere: it misses or misreports exactly these relationships.
