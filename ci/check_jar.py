"""Exercise the distribution JAR, including all four parsers and output preservation."""
from pathlib import Path
import subprocess
import sys
import tempfile

if len(sys.argv) != 2:
    raise SystemExit("Pass the distribution JAR path or run ./gradlew checkJar")
JAR = Path(sys.argv[1]).resolve(strict=True)

with tempfile.TemporaryDirectory() as work:
    folder = Path(work)
    template = folder / "issue.ttl"
    template.write_text("""
        @prefix arch: <https://meta.linked.archi/core#> .
        @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
        @prefix ex: <https://example.org/> .
        ex:Issue a arch:DeliverableTemplate ; skos:prefLabel "Issue" ;
            arch:templateHasFormat "text/markdown", "text/html" ; arch:templateHasSection ex:Rows .
        ex:Rows arch:sectionOrder 1 ; skos:prefLabel "Evidence" ;
            arch:sectionQuery "SELECT ?name WHERE { ?s <https://example.org/name> ?name }" .
    """)
    command = ["java", "-jar", JAR, "--template-file", template, "--template-id", "Issue"]
    triple = '<https://example.org/shop> <https://example.org/name> "Shop"'
    for suffix, document in {
        "ttl": triple + " .",
        "trig": "<https://example.org/g> { " + triple + " . }",
        "nt": triple + " .",
        "nq": triple + " <https://example.org/g> .",
    }.items():
        model = folder / ("model." + suffix)
        model.write_text(document + "\n")
        out = folder / suffix
        subprocess.run([*command, "--data", model, "--format", "all", "--output-dir", out], check=True)
        for ext, marker in (("md", "| Shop |"), ("html", "<td>Shop</td>")):
            if marker not in (out / ("Issue." + ext)).read_text():
                raise SystemExit(f"Missing evidence for {suffix} in {ext}")
    issue = folder / "issued.pdf"
    issue.write_bytes(b"previous")
    attempt = subprocess.run([*command, "--data", model, "--format", "pdf", "-o", issue], capture_output=True)
    if attempt.returncode != 4 or issue.read_bytes() != b"previous":
        raise SystemExit("An unsupported PDF request must preserve the previous issue")
