# Architecture Definition Document

*2026-10-30 · Draft · v1.0*

The primary ArchiMate 4.0 deliverable documenting the target architecture across business, application, and technology domains, and answering for each domain the concerns its viewpoint frames.

- **model:** Claims handling (`:model`)

## 1. Business Domain

Who are the actors and roles, and who is responsible for what?

*Viewpoint:* Organization Viewpoint · *Concerns:* Competencies, authority and responsibilities

**Views**

- Organisation — 3 elements: Application Server, Claims Clerk, Customer

### What in the model belongs in a view of this ArchiMate viewpoint?

What belongs in a view of an ArchiMate 4.0 viewpoint. ArchiMate 4.0 places process, function, service, event and role in a common domain, and viewpoints such as the Technology Viewpoint admit them; listed whenever their type is admitted, every business process would belong in a technology view. An element of the common domain therefore belongs when a relationship connects it, in either direction, to an element of a domain-specific type the same viewpoint admits; every other element belongs when the viewpoint admits its type.

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Bank | Business Actor |  | Assignment → Bank |
| Customer | Business Actor |  | Assignment → Claims Clerk |
| Bank | Role |  |  |
| Claims Clerk | Role |  | Assignment → Handle Claim |

> *Does not prove:* That an element of the common domain left out is irrelevant to the viewpoint; only that nothing of a domain-specific type the viewpoint admits is related to it.

### Who is responsible for what?

Assignments, stated or as DR 2 derives them in line with compositions and aggregations: which actor, role, collaboration, component or node performs which behaviour or plays which role.

*One row per performer and what it is assigned to, with both types.*

| Performer | Performer type | Assigned | Assigned type |
| --- | --- | --- | --- |
| Bank | Business Actor | Bank | Role |
| Claims Clerk | Role | Handle Claim | Process |
| Customer | Business Actor | Claims Clerk | Role |
| Customer | Business Actor | Handle Claim | Process |

> *Does not prove:* Accountability in the RACI sense. An ArchiMate assignment states who performs, not who answers for the outcome.

## 2. Process Cooperation

How do processes cooperate, is each performed by someone, and is every service delivered?

*Viewpoint:* Process Cooperation Viewpoint · *Concerns:* Completeness, Dependencies between processes, Responsibilities

**Views**

*No view in the model follows this viewpoint.*

### What in the model belongs in a view of this ArchiMate viewpoint?

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Broker Portal | Application Component |  |  |
| CRM | Application Component |  | Serving → Policy Administration; ReadAccess → Customer Data |
| Claims Portal | Application Component |  |  |
| Policy Administration | Application Component |  |  |
| crm | Application Component |  |  |
| Bank | Business Actor |  | Assignment → Bank |
| Customer | Business Actor |  | Assignment → Claims Clerk |
| Customer Data | Data Object |  |  |
| Bank | Role |  |  |
| Claims Clerk | Role |  | Assignment → Handle Claim |
| Claim Service | Service |  | Serving → Customer; Serving → Claims Clerk |

> *Does not prove:* That an element of the common domain left out is irrelevant to the viewpoint; only that nothing of a domain-specific type the viewpoint admits is related to it.

### Which processes and functions has nobody been assigned to?

Processes and functions that no active structure element is assigned to. An assignment counts directly or as DR 2 derives it, in line with compositions and aggregations.

**1 found** (Warning) — Completeness, Responsibilities.

*One row per process or function without a performer.*

| Behaviour | Type |
| --- | --- |
| Register Claim | Process |

> *Does not prove:* That nobody performs it. The performer may be assigned to an enclosing process, or the model may stop above that level of detail.

### Which services does nothing realize?

Services that no behaviour or active structure element realizes. A realization counts directly or as DR 2 derives it, through structural relationships in line.

**1 found** (Warning) — Completeness.

*One row per service nothing realizes.*

| Service |
| --- |
| Orphan Service |

> *Does not prove:* That the service is not delivered: it may be bought in, or realized in a model that is not loaded.

## 3. Application Domain

Which applications are there, how do they depend on each other, and who reads and writes which data?

*Viewpoint:* Application Structure Viewpoint · *Concerns:* Application structure, Relationships and dependencies between applications, Structure and dependencies of data and information

**Views**

*No view in the model follows this viewpoint.*

### What in the model belongs in a view of this ArchiMate viewpoint?

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Broker Portal | Application Component |  |  |
| CRM | Application Component |  | Serving → Policy Administration; ReadAccess → Customer Data |
| Claims Portal | Application Component |  |  |
| Policy Administration | Application Component |  |  |
| crm | Application Component |  |  |
| Customer Data | Data Object |  |  |

> *Does not prove:* That an element of the common domain left out is irrelevant to the viewpoint; only that nothing of a domain-specific type the viewpoint admits is related to it.

### Which applications depend on which?

Application components that serve, flow to or trigger one another, directly or through a service one realizes — itself or through the function assigned to it — and the other is served by. With the derivations loaded, a longer chain the valid rules derive counts too, as one hop.

*One row per dependency: the provider, how it provides, the service between where there is one, and the consumer.*

| Provider | How | Via | Consumer |
| --- | --- | --- | --- |
| CRM | Serving |  | Policy Administration |

> *Does not prove:* Runtime coupling or data volume. A modelled flow says that information moves, not how much or how often.

### Who reads and writes which information?

Access relationships by kind: ArchiMate 4.0 types the kind (am4:ReadAccess, am4:WriteAccess, am4:ReadWriteAccess, and am4:Access when it is not stated).

*One row per access: what accesses, the kind of access, and the object accessed.*

| Accessor | Access | Access kind | Object | Object type |
| --- | --- | --- | --- | --- |
| CRM | CRM → Customer Data | Read Access | Customer Data | Data Object |

> *Does not prove:* Ownership of the data. Write access is not mastery; arch:masterDataSource says where that is recorded.

### Which information is read but never written?

Data objects, business objects and artifacts that something reads and nothing writes. Access of an unstated kind (am4:Access) counts as a possible write.

**1 found** (Warning) — Structure and dependencies of data and information.

*One row per object, with how many elements read it.*

| Object | Readers |
| --- | --- |
| Customer Data | 1 |

> *Does not prove:* That the data has no source. It may be written by a system outside the model; that boundary is what the finding asks to discuss.

## 4. Technology Domain

What infrastructure is there, and does every application run on some of it?

*Viewpoint:* Technology Viewpoint · *Concerns:* Stability, security, dependencies and costs of infrastructure, Structure of application platforms and the technology supporting them

**Views**

- Hosting — 1 element: Cloud Server 1

### What in the model belongs in a view of this ArchiMate viewpoint?

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Application Server | Node |  | Serving → CRM; Serving → Policy Administration |
| Cloud Server 1 | Cloud Server |  | Serving → Broker Portal |

> *Does not prove:* That an element of the common domain left out is irrelevant to the viewpoint; only that nothing of a domain-specific type the viewpoint admits is related to it.

### Which application components run on no technology?

Application components that no element of the technology domain serves or realizes, directly or by realizing a service that serves them. With the derivations loaded, a longer chain the valid rules derive counts too, as one hop.

**3 found** (Warning) — Stability, security, dependencies and costs of infrastructure, Structure of application platforms and the technology supporting them.

*One row per application component with no technology under it.*

| Application |
| --- |
| Claims Portal |
| Policy Administration |
| crm |

> *Does not prove:* That it runs nowhere. Where it is hosted may be outside the model, or recorded only in a deployment model that is not loaded.

## 5. Cross-Domain Overview

How do the domains connect, and where would a change propagate across them?

*Viewpoint:* Layered Viewpoint · *Concerns:* Consistency, Impact of change, Reduction of complexity

**Views**

*No view in the model follows this viewpoint.*

### How is the model spread over the ArchiMate domains?

Elements counted by ArchiMate 4.0 domain, read from the domain classes their types specialize, so specializations count where they belong.

*One row per domain, with the number of elements in it.*

| Domain | Elements |
| --- | --- |
| MotivationElement | 7 |
| ApplicationDomainElement | 6 |
| CommonDomainElement | 6 |
| ImplementationAndMigrationDomainElement | 4 |
| StrategyElement | 3 |
| BusinessDomainElement | 2 |
| TechnologyDomainElement | 2 |

> *Does not prove:* Balance. Behaviour of the common domain (process, function, service, event, role …) is counted under am4:CommonDomainElement, because ArchiMate 4.0 gives it no domain of its own.

### Which relationships cross domains, and of which kind?

Relationships whose ends are in different ArchiMate 4.0 domains, read from their direct triples and counted by pair of domains and relationship type. The domains are read from the domain classes, not from type names.

*One row per source domain, relationship type and target domain, with the number of pairs of elements so related.*

| Source domain | Relationship type | Target domain | Relationships |
| --- | --- | --- | --- |
| ImplementationAndMigrationDomainElement | Aggregation | ApplicationDomainElement | 4 |
| TechnologyDomainElement | Serving | ApplicationDomainElement | 2 |
| ImplementationAndMigrationDomainElement | Realization | ApplicationDomainElement | 1 |

> *Does not prove:* Coupling. Relationships touching elements of the common domain are not counted: ArchiMate 4.0 assigns those no domain, so whether they cross one is undefined.

## 6. Implementation & Deployment

Which artifacts realize which applications, and where are they deployed?

*Viewpoint:* Implementation and Deployment Viewpoint · *Concerns:* Structure of application platforms and the technology supporting them

**Views**

*No view in the model follows this viewpoint.*

### What in the model belongs in a view of this ArchiMate viewpoint?

*One row per element: name, type, definition and a "relationship → target" summary of what it points to.*

| Element | Type | Definition | Outgoing |
| --- | --- | --- | --- |
| Broker Portal | Application Component |  |  |
| CRM | Application Component |  | Serving → Policy Administration; ReadAccess → Customer Data |
| Claims Portal | Application Component |  |  |
| Policy Administration | Application Component |  |  |
| crm | Application Component |  |  |
| Customer Data | Data Object |  |  |

> *Does not prove:* That an element of the common domain left out is irrelevant to the viewpoint; only that nothing of a domain-specific type the viewpoint admits is related to it.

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
| Organisation | Organization Viewpoint | Application Server | Node |

> *Does not prove:* That the view is wrong. A viewpoint is a convention; the finding is that the view departs from it, which may be deliberate.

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

### Which relationships are out of step with their direct triple?

Qualified relationships whose type has an unqualified form (arch:unqualifiedForm) but whose rdf:reifies triple term is missing or names other ends, or whose direct triple is not asserted though a qualified predicate leads to them. A proposition is not in error: a resource that reifies its triple without asserting it, and that nothing leads to, as a potential derivation is until it is confirmed. Needs RDF 1.2 triple terms.

**1 found** (Violation) — Quality.

*One row per relationship in error, with what is wrong.*

| Relationship | Type | Source | Target | Problem |
| --- | --- | --- | --- | --- |
| Application Server → CRM | Serving | Application Server | CRM | no rdf:reifies |

> *Does not prove:* That a query over the direct triples is wrong everywhere: it misses or misreports exactly these relationships.
