# A module of an organization's own

Acme keeps a module of its own beside the definitions of the distribution: a template, the Service
Brief, that lists the services of a model and counts them, with its question and its layout.

[Release your own module](../../docs/authoring/modules.md) walks through this example: checking the
module, its digest, giving it to a run, pinning it, and approving its question for a project review.

| File | Holds |
|---|---|
| [acme-services/](acme-services/module.json) | The module: `module.json`, the metamodel, the ontology, the question set, the template and its layout |
| [services.ttl](services.ttl) | A model of two services that conforms to ArchiMate 4.0 and to the module, with the Booking rework project and its change catalogue |
| [scopes.json](scopes.json) | The review index: the Booking rework, whose changes hold the Booking service |

From the distribution directory, with its `bin` on PATH:

```bash
la-generate module check examples/modules/acme-services
la-generate list --model examples/modules/services.ttl --module examples/modules/acme-services
```
