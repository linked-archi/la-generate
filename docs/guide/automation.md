# Run it in a pipeline

Everything a script needs is in the exit status, in a JSON receipt on the standard output and, for
a refused request, in a JSON object on the error stream. The examples run in the unpacked
distribution.

## Read the exit status

| Exit | `generate` and `render` |
| --- | --- |
| 0 | A complete document was written. |
| 1 | Nothing was written: missing evidence without consent to a draft, a wrong input, a failed query, a broken layout or an output error. |
| 2 | The command line was wrong. |
| 3 | A partial draft was written, because `--allow-partial` asked for it. |
| 4 | The format, the template or a query is not supported. |

`list` and `inspect` exit 0 when the report was written, whatever it says: read `readiness`. The
[reference](../reference/diagnostics.md#exit-codes) has the full table.

## Ask for a receipt

Add `--json`. A run that writes a document prints one JSON object on the standard output.

```bash
mkdir -p out
base=https://example.org/retail
cat examples/reviews/architecture.trig examples/reviews/returns-views.trig > out/returns.trig
la-generate generate --model out/returns.trig \
  --scope-file examples/reviews/scopes-returns-views.json \
  --project "$base/returns" --cycle "$base/r1" \
  --template ArchitectureDefinitionDocument --format html \
  --meta '{"date":"2026-12-16","author":"Review team"}' \
  --output out/returns.html --json > out/returns.receipt.json
```

| Field | Meaning |
| --- | --- |
| `state` | `complete` or `partial`. |
| `runId` | The request, as on the document's `Request` line. |
| `sha256`, `bytes` | The digest and the size of the file that was written. |
| `questions`, `unavailable` | How many questions the document asks, and how many were not asked. |
| `gaps` | What makes the document a draft. Empty for a complete one. |
| `diagnostics` | Every gap and every declared exclusion, with its section and question. |
| `reviewApprovals` | In a review that a [module](../authoring/modules.md)'s approval let ask a question: whose approvals did. |

Check the file against its receipt before publishing it.

```bash
python3 - out/returns.html out/returns.receipt.json <<'PY'
import hashlib, json, pathlib, sys
document, receipt = pathlib.Path(sys.argv[1]), json.loads(pathlib.Path(sys.argv[2]).read_text())
assert receipt["state"] == "complete", receipt["gaps"]
assert hashlib.sha256(document.read_bytes()).hexdigest() == receipt["sha256"]
PY
```

This review is complete although ten of its questions are not asked: `unavailable` is 10, `gaps` is
empty, and each of the ten is a diagnostic in the state `excluded`. Read `state`, not whether a list
is empty. See [what a review can establish](reviews.md#what-a-review-can-establish).

## Handle a refusal

A refused request writes nothing to the standard output and no file. With `--json` it writes one
object to the error stream, with `state`, `message` and `diagnostics`.

```bash
code=0
la-generate generate --model examples/reviews/architecture.trig \
  --scope-file examples/reviews/scopes.json \
  --project "$base/returns" --cycle "$base/r1" \
  --template ArchitectureDefinitionDocument --format html \
  --output out/refused.html --json 2> out/refusal.json || code=$?
test "$code" -eq 1
test ! -e out/refused.html
python3 -c 'import json, sys; print(sorted({d["code"] for d in json.load(open(sys.argv[1]))["diagnostics"]}))' out/refusal.json
```

It prints `['missing-view', 'query-policy']`. Route on the `code` of each diagnostic and show its
`message` to a person. Treat a code you do not know as blocking. The
[reference](../reference/diagnostics.md) lists the states and what to do for each.

## Decide before generating

`inspect --json` says what `generate` would do, without asking a question.

```bash
la-generate inspect --model examples/reviews/architecture.trig \
  --scope-file examples/reviews/scopes.json \
  --project "$base/returns" --cycle "$base/r1" \
  --template ArchitectureDefinitionDocument --format html --json > out/inspection.json
python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["templates"][0]["readiness"])' out/inspection.json
```

It prints `incomplete`: a draft is possible, a complete document is not.

## Keep a request in a file

An argument that starts with `@` names a file of arguments. A request kept that way reads the same
in every shell, which matters on Windows, where `cmd.exe` and PowerShell treat the quotes of a JSON
value differently.

```bash
cat > out/request.txt <<'EOF'
# Section 5 of the Returns review, as HTML
generate
--model examples/reviews/architecture.trig
--scope-file examples/reviews/scopes.json
--project https://example.org/retail/returns
--cycle https://example.org/retail/r1
--template "https://meta.linked.archi/archimate4/deliverable-templates#ArchitectureDefinitionDocument"
--section 5
--format html
--meta '{"date":"2026-12-16","author":"Review team"}'
--output "out/returns section 5.html"
EOF
la-generate @out/request.txt
```

- Arguments are separated by spaces or line ends.
- Put a value that holds a space in single or double quotes.
- `#` starts a comment, also in the middle of a line. Put a value that holds one in quotes: every
  IRI with a fragment does.
- Inside quotes a backslash escapes the next character. Write a Windows path with doubled
  backslashes, `"C:\\models\\retail.trig"`, or with forward slashes.

## The same bytes again

A request with the same model file, definitions, selection, inputs, format, section and `--meta`
values gives the same `runId` and the same bytes on another machine. Give `--meta` a `date`: without
one the date is the day of the run, and the next day's document differs.

To write several formats of one review, [save the result once](saved-results.md) and `render` it:
all of them then carry one request.

## In a GitHub Actions job

A job needs Java 25 and the distribution. This one downloads the distribution of a release with its
`SHA256SUMS`, checks the ZIP as the [install page](../install.md) does, generates a document from
the model of the repository it runs in and keeps the document and its receipt as an artifact.

```yaml
jobs:
  architecture-document:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v7
      - uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: '25'
      - name: Get la-generate and check it
        run: |
          release=https://github.com/linked-archi/la-generate/releases/download/v0.4.1
          cd "$RUNNER_TEMP"
          curl -fsSL -O "$release/la-generate-0.4.1.zip" -O "$release/SHA256SUMS"
          sha256sum --check --ignore-missing SHA256SUMS
          unzip -q la-generate-0.4.1.zip
          echo "$RUNNER_TEMP/la-generate-0.4.1/bin" >> "$GITHUB_PATH"
      - name: Generate the document
        run: |
          la-generate generate --model architecture/model.trig \
            --template ArchitectureDefinitionDocument --format html \
            --meta "{\"date\":\"$(date -u +%F)\"}" \
            --output architecture.html --json > receipt.json
      - uses: actions/upload-artifact@v7
        with:
          name: architecture-document
          path: |
            architecture.html
            receipt.json
```

The step fails when the document is refused, so a model that lost a view stops the job. Use
`--allow-partial` and test for exit 3 where a draft is good enough.

## Things to know

- **Who may read the file.** On a POSIX system a document keeps the permissions of the file it
  replaces, and a new one gets what your `umask` gives any new file. Set the mask, or the
  permissions of the directory, where a review document must stay private.
- **Two processes.** `generate` and `render` run a second Java process with a heap of at most
  512 MiB. Count both when you run several at once. See the [limits](../reference/limits.md).
- **Cancelling.** Ctrl+C, or a normal termination, stops the worker and removes its staging files.
  A killed launcher can leave a directory named `.la-generate-…` beside the destination.
- **No network.** The commands read local files only.
