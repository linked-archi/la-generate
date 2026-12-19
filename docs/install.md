# Install

la-generate runs on Java and needs nothing else: no other runtime, no database and no network.

## What you need

A Java runtime, version 25, on `PATH`. A JRE is enough. The build is checked with Eclipse Temurin 25.

```sh
java -version
```

## Get the distribution

The distribution is one file, `la-generate-<version>.zip`. Each release has it on the
[releases page](https://github.com/linked-archi/la-generate/releases), with a file `SHA256SUMS`
that holds the SHA-256 of each file of the release. Download both into one directory and check
the ZIP before you unpack it.

```sh
sha256sum --check --ignore-missing SHA256SUMS
```

On macOS the command is `shasum -a 256 --check --ignore-missing SHA256SUMS`. Both check the files
that are there and pass over one you did not download.

Unpack the ZIP where you keep tools and put its `bin` directory on `PATH`.

```sh
unzip la-generate-0.3.0.zip -d "$HOME/tools"
export PATH="$HOME/tools/la-generate-0.3.0/bin:$PATH"
```

Then check that it starts. It prints its version.

```bash
la-generate --version
```

## Build it from the source

A version that has no release yet, or a change of your own, is built from the source with Git and
a JDK 25. The first build downloads Gradle and the libraries.

```sh
git clone https://github.com/linked-archi/la-generate.git
cd la-generate
./gradlew distZip
ls build/distributions/
```

The ZIP in `build/distributions/` is unpacked the same way.

## What the distribution holds

| Path | Holds |
| --- | --- |
| `bin/la-generate`, `bin/la-generate.bat` | The launchers for a POSIX shell and for Windows |
| `lib/` | The generator and its libraries, with the definitions of Core, ArchiMate 3.2 and 4.0 and the Architecture Decisions extension |
| `examples/reviews/` | A small retail model with three reviews, used throughout these pages |
| `docs/` | These pages as Markdown |
| `src/main/resources/document-run.schema.json` | The JSON Schema of the structured result |
| `README.md`, `CHANGELOG.md`, `LICENSE`, `NOTICE` | The introduction, the release notes and the licences |

The examples in these pages run from the unpacked directory, with `la-generate` on `PATH`.

## The single JAR

Each release also has `la-generate-<version>-all.jar`, one file with everything in it. It takes
the same commands and options, and `SHA256SUMS` lists it too. From the source,
`./gradlew shadowJar` writes it into `build/libs/`.

```sh
java -jar la-generate-0.3.0-all.jar --version
```

## On Windows

The launcher is `bin\la-generate.bat`. It takes the same commands and options. In PowerShell,
`Get-FileHash la-generate-0.3.0.zip` prints the SHA-256 of the download, to compare with the one
in `SHA256SUMS`.

The examples in these pages are written for a POSIX shell. `cmd.exe` and PowerShell read quotes
differently, so a request that holds JSON or a space is best kept in an
[argument file](guide/automation.md#keep-a-request-in-a-file), which is read the same way everywhere.

```text
la-generate.bat @request.txt
```

## Memory

`generate` and `render` do their work in a second Java process with a heap of at most 512 MiB. Give
the launcher less with `JAVA_OPTS` or `LA_GENERATE_OPTS` and the worker gets less too. See the
[limits](reference/limits.md).

```sh
LA_GENERATE_OPTS=-Xmx256m la-generate list --model examples/reviews/architecture.trig
```
