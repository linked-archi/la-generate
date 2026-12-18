/** Test the published editor kernel against qualifyMeta's JVM results. No application dependency. */
import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { readFileSync, rmSync, writeFileSync } from 'node:fs'
import { N3MetamodelLoader } from '@linked.archi/kernel/metamodel-manager/metamodel-loader.js'
import { buildQuery, listQuestions } from '@linked.archi/kernel/model-manager/questions.js'
import { OxigraphRdfStore, toOxQuad } from '@linked.archi/kernel/rdf-engine/rdf-store.js'
import { N3TtlParser } from '@linked.archi/kernel/rdf-engine/ttl-parser.js'
import { Store } from 'oxigraph'

const root = new URL('../../', import.meta.url)
const kernel = new URL('../', import.meta.resolve('@linked.archi/kernel'))
const reports = new URL('build/reports/', root)
const output = new URL('kernel-parity.tsv', reports)
rmSync(output, { force: true })
const version = JSON.parse(readFileSync(new URL('package.json', kernel))).version
const deps = JSON.parse(readFileSync(new URL('package.json', import.meta.url))).devDependencies
assert.equal(version, deps['@linked.archi/kernel'])
const lock = readFileSync(new URL('gradle/meta.properties', root), 'utf8')
const pins = new Map(lock.split(/\r?\n/).map(line => line.split('=')))
const digest = value => createHash('sha256').update(value).digest('hex')
const arch = 'https://meta.linked.archi/core#'

function fixture(path, bundled) {
  const bytes = readFileSync(new URL('src/test/resources/meta/' + path, root))
  assert.equal(digest(bytes), pins.get('fixture.' + path), 'Fixture drift in ' + path)
  if (bundled) {
    const installed = readFileSync(new URL('assets/' + bundled, kernel))
    assert.equal(digest(installed), digest(bytes), 'Kernel asset drift in ' + bundled)
  }
  return bytes.toString('utf8')
}

function select(store, sparql) {
  const answer = store.query(sparql)
  assert.equal(answer.type, 'bindings')
  return answer.results
}

function load(store, text, graph) {
  store.load(text, { format: 'text/turtle', graph })
}

// The editor reports one status per document. Read every individual from the manifest graph.
// Load approved templates in a separate store so that they cannot affect question results.
function catalogue(store, loaded, expected, templates) {
  const skipped = loaded.assets.filter(a => a.via === 'arch:hasDeliverableTemplate')
  assert.equal(skipped.length, 1)
  assert.equal(skipped[0].outcome, 'skipped')
  const ids = select(store, `SELECT DISTINCT ?id WHERE {
    GRAPH <${loaded.manifestGraphIri}> { <${loaded.metamodelIri}> <${arch}hasDeliverableTemplate> ?id }
  }`).map(row => row.id.value)
  assert.equal(ids.length, 4)
  const definitions = new OxigraphRdfStore()
  try {
    load(definitions, fixture('core/core-deliverable-templates.ttl'))
    const declared = () => select(definitions, `SELECT ?id WHERE { ?id a <${arch}DeliverableTemplate> }`)
      .map(row => row.id.value).sort()
    const core = declared()
    assert.equal(core.length, 3)
    assert.deepEqual([...core, ...ids].sort(), expected, 'Manifest template identity mismatch')
    load(definitions, templates)
    assert.deepEqual(declared(), expected, 'Unresolved or unexpected template individual')
    return ids.length
  } finally {
    definitions.dispose()
  }
}

const viewpointScope = new Set([
  'https://meta.linked.archi/core-questions#viewpoint-scope',
  'https://meta.linked.archi/archimate4/questions#viewpoint-scope'
])

// Compare bags, including duplicate counts. Only the GROUP_CONCAT member order is unspecified.
// Kernel SELECT returns {value} for literals, so also check a typed replay over its public quads.
function canonicalRows(run, rows, source, typed) {
  const { columns } = run
  return rows.map(row => {
    if (source !== 'jvm') {
      for (const key of Object.keys(row)) assert.ok(columns.includes(key), 'Extra binding ' + key)
    } else assert.equal(row.length, columns.length)
    return JSON.stringify(columns.map((name, i) => {
      const term = source === 'jvm' ? row[i] : row[name]
      if (term == null) return null
      if (term.type === 'iri' || term.termType === 'NamedNode') return ['iri', term.value]
      if (source === 'jvm') assert.equal(term.type, 'literal')
      if (source === 'oxigraph') assert.equal(term.termType, 'Literal')
      const outgoing = name === 'outgoing' && viewpointScope.has(run.iri)
      const value = ['literal', outgoing ? term.value.split('; ').sort() : term.value]
      if (typed) value.push(term.datatype?.value ?? term.datatype, term.language || '', term.direction || '')
      return value
    }))
  }).sort()
}

// On these two questions only, RDF4J emits "" for an empty aggregate and Oxigraph leaves
// the binding absent. Apply that conversion in one direction and count it in the report.
function expectedRows(run) {
  let empty = 0
  const rows = run.rows.map(row => row.map((term, i) => {
    if (viewpointScope.has(run.iri) && run.columns[i] === 'outgoing' && term?.value === '') {
      assert.deepEqual(term, { type: 'literal', value: '', datatype: 'http://www.w3.org/2001/XMLSchema#string' })
      empty++
      return null
    }
    return term
  }))
  return { rows, empty }
}

function checkRuns(store, language, layout, inferred, lines) {
  const replay = new Store(store.getQuads().map(toOxQuad))
  const questions = new Map(listQuestions(store).map(q => [q.iri, q]))
  assert.equal(questions.size, language.questions)
  const ids = [...questions.keys()].sort()
  for (const scenario of ['all', 'required']) {
    assert.deepEqual(language.runs.filter(r => r.scenarios.includes(scenario)).map(r => r.iri).sort(), ids)
  }
  for (const run of language.runs) {
    const question = questions.get(run.iri)
    const label = [language.stem, layout, inferred, run.iri, JSON.stringify(run.bindings)].join(' ')
    const names = Object.keys(run.bindings).sort()
    for (const scenario of ['all', 'required']) {
      if (run.scenarios.includes(scenario)) {
        const params = question.parameters.filter(p => scenario === 'all' || !p.optional)
        assert.deepEqual(names, params.map(p => p.name).sort(), 'Parameter declarations differ for ' + label)
      }
    }
    const query = buildQuery(question, run.bindings, { limit: null })
    const rows = select(store, query)
    const expected = expectedRows(run)
    assert.deepEqual(canonicalRows(run, rows, 'kernel', false),
      canonicalRows(run, expected.rows, 'jvm', false), label)
    const typed = replay.query(query).map(row => Object.fromEntries(row))
    const actual = canonicalRows(run, typed, 'oxigraph', true)
    assert.deepEqual(actual, canonicalRows(run, expected.rows, 'jvm', true), label + ' typed')
    for (const check of run.checks) {
      const values = rows.map(row => row[check.column]?.value).filter(value => value != null)
      assert.deepEqual([...new Set(values)].sort(), check.values, label + ' ' + check.column)
    }
    lines.push([version, language.stem, layout, inferred, run.iri, JSON.stringify(run.bindings),
      run.scenarios.join(','), run.checks.length, rows.length, expected.empty, digest(actual.join('\n'))].join('\t'))
  }
}

async function compare(language, lines) {
  const { directory, stem, manifest } = language
  const bundle = stem === 'archimate4' ? 'archimate4' : 'archimate3'
  const doc = suffix => fixture(`${directory}/${stem}-${suffix}.ttl`, `${bundle}/${stem}-${suffix}.ttl`)
  const model = fixture(`examples/${stem}-questions-example.ttl`)
  assert.equal(digest(model), language.modelDigest, 'Stale JVM model')
  const manifestText = doc('metamodel')
  const docs = ['core/core-onto.ttl', 'core/core-questions.ttl'].map(path => fixture(path, path))
  docs.push(manifestText, ...['onto', 'viewpoints', 'questions', 'tax', 'reference-data'].map(doc))
  const checks = language.runs.reduce((n, run) => n + run.checks.length, 0)
  assert.equal(checks, stem === 'archimate4' ? 50 : 47)
  assert.equal(language.runs.length, stem === 'archimate4' ? 70 : 64)
  assert.ok(language.inferred.length > 0)
  let templates
  for (const layout of ['named', 'merged']) {
    const store = new OxigraphRdfStore()
    try {
      if (layout === 'named') {
        const loader = new N3MetamodelLoader(new N3TtlParser(), store)
        await loader.loadCoreAssets()
        const loaded = await loader.loadMetamodelFromManifest(manifestText)
        assert.equal(loaded.metamodelIri, manifest)
        templates = catalogue(store, loaded, language.templates, fixture(`${directory}/${stem}-deliverable-templates.ttl`))
      } else {
        for (const text of docs) load(store, text)
      }
      load(store, model)
      checkRuns(store, language, layout, false, lines)
      // Use exactly the extra class assertions from the JVM fixture, without changing its queries.
      load(store, language.inferred.map(([s, type]) => `<${s}> a <${type}> .`).join('\n'))
      checkRuns(store, language, layout, true, lines)
    } finally {
      store.dispose()
    }
  }
  console.log(`${stem} · ${templates} templates + Core · ${language.questions} questions · ${checks} expected columns · ${language.runs.length} bindings × 4`)
}

const cases = JSON.parse(readFileSync(new URL('question-cases.json', reports)))
assert.equal(cases.version, 1)
assert.equal(cases.lockDigest, digest(lock), 'JVM and kernel checks use different Meta locks')
assert.deepEqual(cases.languages.map(lang => lang.stem).sort(), ['archimate3.2', 'archimate4'])
const lines = ['kernel\tlanguage\tmetamodel\tinferred\tquestion\tbindings\tscenarios\tchecks\trows\temptyOutgoing\tsha256']
for (const language of cases.languages) await compare(language, lines)
const exceptions = lines.slice(1).filter(line => Number(line.split('\t')[9]) > 0).length
writeFileSync(output, lines.join('\n') + '\n')
console.log(`Kernel ${version} · ${lines.length - 1} comparisons passed · ${exceptions} with empty outgoing aggregates`)
