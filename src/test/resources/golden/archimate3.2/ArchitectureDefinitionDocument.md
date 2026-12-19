# Architecture Definition Document

*2026-10-30 · Draft · v1.0*

The primary ArchiMate deliverable documenting the target architecture across business, application, and technology layers, and answering for each layer the concerns its viewpoint frames. Aligned with TOGAF Architecture Definition Document.

- **model:** Claims handling (`:model`)

## 1. Business Organization

Who are the actors and roles, and who is responsible for what?

*Viewpoint:* Organization Viewpoint · *Concerns:* Competencies, authority and responsibilities

**Views**

- Organization — 3 elements: Application Server, Claims Clerk, Customer

### What in the model belongs in a view of this viewpoint?

Elements whose type the viewpoint admits — a type it names or a specialisation of one — each with its outgoing relationships summarised. The viewpoint is the one statement of what a view or a deliverable section covers.

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Bank | Business Actor |  | Assignment → Bank |
| Customer | Business Actor |  | Assignment → Claims Clerk |
| Bank | Business Role |  |  |
| Claims Clerk | Business Role |  | Assignment → Handle Claim |

> *Does not prove:* That the elements belong in one diagram. A viewpoint says what may appear, not what should be drawn together.

### Who is responsible for what?

Assignments, stated or as DR 2 derives them in line with compositions and aggregations: which actor, role, collaboration, component or node performs which behaviour or plays which role.

*One row per performer and what it is assigned to, with both types.*

| Performer | Performer type | Assigned | Assigned type |
| --- | --- | --- | --- |
| Bank | Business Actor | Bank | Business Role |
| CRM | Application Component | Customer Management | Application Function |
| Claims Clerk | Business Role | Handle Claim | Business Process |
| Customer | Business Actor | Claims Clerk | Business Role |
| Customer | Business Actor | Handle Claim | Business Process |

> *Does not prove:* Accountability in the RACI sense. An ArchiMate assignment states who performs, not who answers for the outcome.

## 2. Business Process Cooperation

How do processes cooperate, is each performed by someone, and is every service delivered?

*Viewpoint:* Business Process Cooperation Viewpoint · *Concerns:* Completeness, Dependencies between business processes, Responsibilities

**Views**

*No view in the model follows this viewpoint.*

### What in the model belongs in a view of this viewpoint?

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Broker Portal | Application Component |  |  |
| CRM | Application Component |  | Assignment → Customer Management; ReadAccess → Customer Data; WriteAccess → Policy Data |
| Claims Portal | Application Component |  |  |
| Policy Administration | Application Component |  | ReadAccess → Policy Data |
| crm | Application Component |  |  |
| Customer Management | Application Function |  | Realization → Customer Lookup |
| Customer Lookup | Application Service |  | Serving → Policy Administration |
| Orphan Service | Application Service |  |  |
| Bank | Business Actor |  | Assignment → Bank |
| Customer | Business Actor |  | Assignment → Claims Clerk |
| Handle Claim | Business Process | Settle a claim. | Realization → Claim Service; Realization → Claims settled within 24h; Realization → Claims Management |
| Register Claim | Business Process |  |  |
| Bank | Business Role |  |  |
| Claims Clerk | Business Role |  | Assignment → Handle Claim |
| Claim Service | Business Service |  | Serving → Customer; Serving → Claims Clerk |
| Customer Data | Data Object |  |  |
| Policy Data | Data Object |  |  |

> *Does not prove:* That the elements belong in one diagram. A viewpoint says what may appear, not what should be drawn together.

### Which processes and functions has nobody been assigned to?

Business, application and technology processes and functions that no active structure element is assigned to. An assignment counts directly or as DR 2 derives it, in line with compositions and aggregations.

**1 found** (Warning) — Completeness, Responsibilities.

*One row per process or function without a performer, with the kind asked about.*

| Behaviour | Type |
| --- | --- |
| Register Claim | Business Process |

> *Does not prove:* That nobody performs it. The performer may be assigned to an enclosing process, or the model may stop above that level of detail.

### Which services does nothing realize?

Business, application and technology services that no behaviour or active structure element realizes. A realization counts directly or as DR 2 derives it, through structural relationships in line.

**1 found** (Warning) — Completeness.

*One row per service nothing realizes, with the kind of service.*

| Service | Type |
| --- | --- |
| Orphan Service | Application Service |

> *Does not prove:* That the service is not delivered: it may be bought in, or realized in a model that is not loaded.

## 3. Application Cooperation

Which applications are there, how do they depend on each other, and who reads and writes which data?

*Viewpoint:* Application Cooperation Viewpoint · *Concerns:* Relationships and dependencies between applications, Structure and dependencies of the data and information used

**Views**

*No view in the model follows this viewpoint.*

### What in the model belongs in a view of this viewpoint?

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Broker Portal | Application Component |  |  |
| CRM | Application Component |  | Assignment → Customer Management; ReadAccess → Customer Data; WriteAccess → Policy Data |
| Claims Portal | Application Component |  |  |
| Policy Administration | Application Component |  | ReadAccess → Policy Data |
| crm | Application Component |  |  |
| Customer Management | Application Function |  | Realization → Customer Lookup |
| Customer Lookup | Application Service |  | Serving → Policy Administration |
| Orphan Service | Application Service |  |  |
| Customer Data | Data Object |  |  |
| Policy Data | Data Object |  |  |

> *Does not prove:* That the elements belong in one diagram. A viewpoint says what may appear, not what should be drawn together.

### Which applications depend on which?

Application components that serve, flow to or trigger one another, directly or through an application service one realizes — itself or through the function assigned to it — and the other is served by. With the derivations loaded, a longer chain the valid rules derive counts too, as one hop.

*One row per dependency: the provider, how it provides, the service between where there is one, and the consumer.*

| Provider | How | Via | Consumer |
| --- | --- | --- | --- |
| CRM | realises a service serving | Customer Lookup | Policy Administration |

> *Does not prove:* Runtime coupling or data volume. A modelled flow says that information moves, not how much or how often.

### Who reads and writes which information?

Access relationships by kind: ArchiMate 3.2 types the kind (am:ReadAccess, am:WriteAccess, am:ReadWriteAccess, and am:Access when it is not stated).

*One row per access: what accesses, the kind of access, and the object accessed.*

| Accessor | Access | Access kind | Object | Object type |
| --- | --- | --- | --- | --- |
| CRM | CRM → Customer Data | Read Access | Customer Data | Data Object |
| Policy Administration | Policy Administration → Policy Data | Read Access | Policy Data | Data Object |
| CRM | CRM → Policy Data | Write Access | Policy Data | Data Object |

> *Does not prove:* Ownership of the data. Write access is not mastery; arch:masterDataSource says where that is recorded.

### Which information is read but never written?

Data objects, business objects (contracts too) and artifacts that something reads and nothing writes. Access of an unstated kind (am:Access) counts as a possible write.

**1 found** (Warning) — Structure and dependencies of the data and information used.

*One row per object, with how many elements read it.*

| Object | Readers |
| --- | --- |
| Customer Data | 1 |

> *Does not prove:* That the data has no source. It may be written by a system outside the model; that boundary is what the finding asks to discuss.

## 4. Technology Infrastructure

What infrastructure is there, and does every application run on some of it?

*Viewpoint:* Technology Viewpoint · *Concerns:* Stability, security, dependencies and costs of the infrastructure, Structure of application platforms and how they relate to supporting technology

**Views**

- Hosting — 1 element: Cloud Server 1

### What in the model belongs in a view of this viewpoint?

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Application Server | Node |  | Serving → CRM; Serving → Customer Management |
| Cloud Server 1 | Cloud Server |  | Serving → Broker Portal |

> *Does not prove:* That the elements belong in one diagram. A viewpoint says what may appear, not what should be drawn together.

### Which application components run on no technology?

Application components that no element of the technology layer serves or realizes, directly or by realizing a service that serves them. Equipment and facilities are nodes, so they count as technology. With the derivations loaded, a longer chain the valid rules derive counts too, as one hop.

**3 found** (Warning) — Stability, security, dependencies and costs of the infrastructure, Structure of application platforms and how they relate to supporting technology.

*One row per application component with no technology under it.*

| Application |
| --- |
| Claims Portal |
| Policy Administration |
| crm |

> *Does not prove:* That it runs nowhere. Where it is hosted may be outside the model, or recorded only in a deployment model that is not loaded.

## 5. Cross-Layer Overview

How do the layers connect, and where would a change propagate across them?

*Viewpoint:* Layered Viewpoint · *Concerns:* Consistency, Impact of change, Reduction of complexity

**Views**

*No view in the model follows this viewpoint.*

### How is the model spread over the ArchiMate layers?

Elements counted by ArchiMate 3.2 layer, read from the layer classes their types specialize, so specializations count where they belong.

*One row per layer, with the number of elements in it.*

| Layer | Elements |
| --- | --- |
| ApplicationLayerElement | 10 |
| BusinessLayerElement | 7 |
| MotivationElement | 7 |
| ImplementationAndMigrationLayerElement | 4 |
| StrategyLayerElement | 3 |
| TechnologyLayerElement | 2 |

> *Does not prove:* Balance. The physical elements — equipment, facilities, distribution networks, materials — count in the technology layer, which they are part of; location, grouping and junctions belong to no layer and are not counted.

### Which relationships cross layers, and of which kind?

Relationships whose ends are in different ArchiMate 3.2 layers, read from their direct triples and counted by pair of layers and relationship type. The layers are read from the layer classes, not from type names.

*One row per source layer, relationship type and target layer, with the number of pairs of elements so related.*

| Source layer | Relationship type | Target layer | Relationships |
| --- | --- | --- | --- |
| ImplementationAndMigrationLayerElement | Aggregation | ApplicationLayerElement | 4 |
| TechnologyLayerElement | Serving | ApplicationLayerElement | 2 |
| BusinessLayerElement | Realization | MotivationElement | 1 |
| BusinessLayerElement | Realization | StrategyLayerElement | 1 |
| ImplementationAndMigrationLayerElement | Realization | ApplicationLayerElement | 1 |

> *Does not prove:* Coupling. A relationship to an element of no layer (location, grouping, junction) is not counted, and one between a physical element and another technology element stays within the technology layer, which the physical elements are part of.

## 6. Implementation & Deployment

Which artifacts realize which applications, and where are they deployed?

*Viewpoint:* Implementation and Deployment Viewpoint · *Concerns:* Structure of application platforms and how they relate to supporting technology

**Views**

*No view in the model follows this viewpoint.*

### What in the model belongs in a view of this viewpoint?

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Broker Portal | Application Component |  |  |
| CRM | Application Component |  | Assignment → Customer Management; ReadAccess → Customer Data; WriteAccess → Policy Data |
| Claims Portal | Application Component |  |  |
| Policy Administration | Application Component |  | ReadAccess → Policy Data |
| crm | Application Component |  |  |
| Customer Management | Application Function |  | Realization → Customer Lookup |
| Customer Lookup | Application Service |  | Serving → Policy Administration |
| Orphan Service | Application Service |  |  |
| Customer Data | Data Object |  |  |
| Policy Data | Data Object |  |  |

> *Does not prove:* That the elements belong in one diagram. A viewpoint says what may appear, not what should be drawn together.

## 7. Realization Roadmap

Which work packages deliver this architecture, and what does each deliverable realize?

*Viewpoint:* Implementation and Migration Viewpoint · *Concerns:* Architecture vision

**Views**

*No view in the model follows this viewpoint.*

### What does each work package deliver, and what does that realize?

Work packages, the deliverables they realize, and the architecture elements those deliverables realize. A realization counts directly or as DR 2 derives it, through structural relationships in line.

*One row per work package, deliverable and element realized.*

| Work package | Deliverable | Realized | Realized type |
| --- | --- | --- | --- |
| CRM upgrade | Upgraded CRM | CRM | Application Component |
| CRM upgrade | Upgraded CRM | Customer Management | Application Function |
| CRM upgrade | Upgraded CRM | Customer Lookup | Application Service |

> *Does not prove:* Schedule or progress. ArchiMate records what a work package produces, not when.

## Appendix. Quality of this Description

Can the reader rely on this document as a complete, consistent description?

*Concerns:* Completeness, Consistency, Quality

### Which elements does their view's viewpoint not admit?

Elements presented in a view whose viewpoint states the concepts it admits (arch:includesConcept), and whose type is neither one of them nor a specialisation of one. Views whose viewpoint the loaded metamodels do not define are the subject of "Which views follow a viewpoint the loaded metamodels do not define?".

**1 found** (Warning) — Quality.

*One row per element out of place: the view, its viewpoint, the element and its type.*

| View | Viewpoint | Element | Type |
| --- | --- | --- | --- |
| Organization | Organization Viewpoint | Application Server | Node |

> *Does not prove:* That the view is wrong. A viewpoint is a convention; the finding is that the view departs from it, which may be deliberate.

### Which elements appear in no view?

Elements of the model that no diagram, catalogue or matrix presents.

**28 found** (Info) — Quality.

*One row per element without arch:inView.*

| Element | Type |
| --- | --- |
| Broker Portal | Application Component |
| CRM | Application Component |
| Claims Portal | Application Component |
| Policy Administration | Application Component |
| crm | Application Component |
| Customer Management | Application Function |
| Customer Lookup | Application Service |
| Orphan Service | Application Service |
| Handle Claim | Business Process |
| Register Claim | Business Process |
| Bank | Business Role |
| Claim Service | Business Service |
| Claims Management | Capability |
| Fraud Detection | Capability |
| Customer Data | Data Object |
| Policy Data | Data Object |
| Upgraded CRM | Deliverable |
| Faster claims | Goal |
| Baseline | Plateau |
| Target | Plateau |
| Digital first | Principle |
| Unbacked principle | Principle |
| Claims settled within 24h | Requirement |
| Unrealized requirement | Requirement |
| CEO | Stakeholder |
| CRM upgrade | Work Package |
| Keep claims for ten years | Regulatory Constraint |
| Customer Insight | Strategic Capability |

> *Does not prove:* That the element is irrelevant. Much of a model is only ever queried; this matters where a deliverable is read as complete.

### Which elements take part in no relationship?

Elements that are neither the source nor the target of any relationship.

**8 found** (Info) — Quality.

*One row per unconnected element.*

| Element | Type |
| --- | --- |
| crm | Application Component |
| Orphan Service | Application Service |
| Register Claim | Business Process |
| Fraud Detection | Capability |
| Unbacked principle | Principle |
| Unrealized requirement | Requirement |
| Keep claims for ten years | Regulatory Constraint |
| Customer Insight | Strategic Capability |

> *Does not prove:* That the element is unused or safe to delete. It may be context drawn on a diagram, or its relationships may be in a model that is not loaded.

### Which elements have no definition?

Elements, of one type or of any, with no skos:definition.

**32 found** (Info) — Quality.

*One row per element without a definition.*

| Element | Type |
| --- | --- |
| Broker Portal | Application Component |
| CRM | Application Component |
| Claims Portal | Application Component |
| Policy Administration | Application Component |
| crm | Application Component |
| Customer Management | Application Function |
| Customer Lookup | Application Service |
| Orphan Service | Application Service |
| Bank | Business Actor |
| Customer | Business Actor |
| Register Claim | Business Process |
| Bank | Business Role |
| Claims Clerk | Business Role |
| Claim Service | Business Service |
| Claims Management | Capability |
| Fraud Detection | Capability |
| Customer Data | Data Object |
| Policy Data | Data Object |
| Upgraded CRM | Deliverable |
| Faster claims | Goal |
| Application Server | Node |
| Baseline | Plateau |
| Target | Plateau |
| Digital first | Principle |
| Unbacked principle | Principle |
| Claims settled within 24h | Requirement |
| Unrealized requirement | Requirement |
| CEO | Stakeholder |
| CRM upgrade | Work Package |
| Cloud Server 1 | Cloud Server |
| Keep claims for ten years | Regulatory Constraint |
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

### Which relationships are out of step with their direct triple?

Qualified relationships whose type has an unqualified form (arch:unqualifiedForm) but whose rdf:reifies triple term is missing or names other ends, or whose direct triple is not asserted though a qualified predicate leads to them. A proposition is not in error: a resource that reifies its triple without asserting it, and that nothing leads to, as a potential derivation is until it is confirmed. Needs RDF 1.2 triple terms.

**1 found** (Violation) — Quality.

*One row per relationship in error, with what is wrong.*

| Relationship | Type | Source | Target | Problem |
| --- | --- | --- | --- | --- |
| Application Server → CRM | Serving | Application Server | CRM | no rdf:reifies |

> *Does not prove:* That a query over the direct triples is wrong everywhere: it misses or misreports exactly these relationships.
