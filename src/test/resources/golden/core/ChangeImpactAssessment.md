# Change Impact Assessment

*2026-10-30 · Draft · v1.0*

An assessment document for evaluating the impact of a proposed architecture change to one element. Covers impact propagation, the views that present the element, the architecture states involved, and migration planning. Used for change governance and decision-making.

- **model:** Claims handling (`:model`)
- **focus:** CRM (`:crm`)

## 1. Impact Analysis

What is the element related to, what depends on it, and what reaches it within two steps — what is affected if it changes?

*Viewpoint:* Impact Analysis · *Concerns:* Dependencies, Evolution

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
| outgoing | Serving | Policy Administration |

> *Does not prove:* A runtime dependency. A modelled relationship is a statement someone made, not an observed call.

### What depends on this element?

Concepts that depend on the element, directly or through one concept between, along the dependencies the metamodels align with the core's: arch:dependsOn and its subproperties, and arch:dependencyOf and its subproperties read the other way, as ArchiMate's serving is.

*One row per path: its length, the concept that depends on the element, the concept between, and the predicates followed.*

| Hops | Dependent | First predicate | Via | Second predicate |
| --- | --- | --- | --- | --- |
| 1 | Policy Administration | Serves |  |  |

> *Does not prove:* That nothing else depends on the element. Only what the model states is followed, along the predicates a metamodel aligns with arch:dependsOn or arch:dependencyOf, two steps at most.

### What reaches this element within two hops?

Concepts from which a path of one or two relationships, read from their direct triples, ends at the element, with the relationship types along the way.

*One row per path: its length, the concept it starts from, the concept between, and the relationship types.*

| Hops | Dependent | First type | Via | Second type |
| --- | --- | --- | --- | --- |
| 1 | Application Server | Serving |  |  |
| 1 | Baseline | Aggregation |  |  |
| 1 | Target | Aggregation |  |  |
| 1 | Upgraded CRM | Realization |  |  |
| 2 | CRM upgrade | Realization | Upgraded CRM | Realization |

> *Does not prove:* Impact. Reachability is not dependency: an assignment followed by an association does not make the last concept depend on the first. Read the types, and use a language's impact question where there is one.

## 2. Dependency Assessment

Which views present the element and its dependencies, and need revising with the change?

*Viewpoint:* Dependency Matrix · *Concerns:* Dependencies

**Views**

*No view in the model follows this viewpoint.*

### Which views show this element?

The views that present the element, with their viewpoints.

*None in this model.*

> *Does not prove:* That a view not listed leaves it out on purpose: a view drawn without arch:inView may still place it.

## 3. Gap Analysis

What in the model is baseline, target or still awaiting approval?

*Viewpoint:* Gap Analysis · *Concerns:* Evolution

**Views**

*No view in the model follows this viewpoint.*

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

## 4. Migration Roadmap

Planned evolution steps to implement the change.

*Viewpoint:* Roadmap · *Concerns:* Evolution

**Views**

*No view in the model follows this viewpoint.*
