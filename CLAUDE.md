# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

YJ Schema Validator is a Java CLI tool for validating YAML and JSON files against JSON Schema definitions (drafts 2019-09/2020-12). Built with Spring Boot 4.1.x, it uses Jackson 3.x for parsing and NetworkNT `json-schema-validator` 3.x for validation. Exact versions live in `pom.xml` — don't duplicate them here.

## Build & Test Commands

```bash
# Build (includes tests + JaCoCo coverage)
./mvnw clean package

# Run tests only
./mvnw test

# Run a specific test class
./mvnw test -Dtest=YamlSchemaValidatorTest

# Run a specific test method
./mvnw test -Dtest=YamlSchemaValidatorTest#shouldValidateYamlSuccessfully

# CI build (used by GitHub Actions)
./mvnw -B package --file pom.xml -Pdefault --no-transfer-progress

# Run the application
java -jar target/yj-schema-validator-*.jar [options] [files...]
```

## Architecture

The application follows a Spring Boot CLI runner pattern:

1. **`YamlSchemaValidatorApplication`** — Spring Boot entry point
2. **`YamlSchemaValidatorRunner`** — `ApplicationRunner` that processes CLI arguments and orchestrates validation
3. **`YamlSchemaValidator`** — Core validation logic: loads schemas (local/remote), parses YAML/JSON via Jackson, validates against JSON Schema using NetworkNT, supports multi-document YAML and stdin
4. **`YamlSchemaValidatorConfig`** — Spring `@ConfigurationProperties` bean holding all CLI options (files, schema, reportType, httpTimeout, schemaOverride, ignoreSslErrors, color, reportFileName)

**Output pipeline** (`output/` package):
- `FilesOutput` — Wraps validation results; formats as colored text, JSON, or YAML
- `FilesOutputToJunit` — Generates JUnit XML reports
- `FilesOutputToSarif` — Generates SARIF JSON reports (17 model classes in `sarif/` subpackage)

**Report types** defined in `config/ReportType` enum: `TEXT`, `YAML`, `JSON`, `JUNIT`, `SARIF`

## Code Style & Quality

Three tools enforce code quality at the `validate` phase (all fail the build):

- **Spring Java Format** (`spring-javaformat-maven-plugin`) — tab indentation, Spring formatting conventions
- **Checkstyle** (`maven-checkstyle-plugin` + `spring-javaformat-checkstyle`) — file max 800 lines, method max 80 lines
- **PMD** (`maven-pmd-plugin`) — best practices, code style, design, error prone, multithreading, performance rules

```bash
# Auto-format code
./mvnw spring-javaformat:apply

# Check all style violations
./mvnw validate

# Check PMD violations only
./mvnw validate 2>&1 | grep "PMD Failure"

# Check Checkstyle violations only
./mvnw validate 2>&1 | grep -E "violations|ERROR.*\.java"

# Format then validate
./mvnw spring-javaformat:apply && ./mvnw validate
```

**Config files**: `checkstyle.xml`, `checkstyle-suppressions.xml`, `pmd-ruleset.xml` at project root.

### Coding Standards
- **Indentation**: Tabs (enforced by spring-javaformat)
- **Imports**: Always use `import` statements — never use fully qualified class names inline
- **Lombok**: `@Data` for POJOs, `@Getter`/`@Setter` for fields, `@Slf4j` for logging
- **Logging**: SLF4J via `@Slf4j` — no `System.out.println`
- **Error handling**: Descriptive exceptions; include original cause when rethrowing

## Key Technical Details

- **Java 17+** required
- **Jackson 3.x** — uses `tools.jackson` package namespace (not `com.fasterxml.jackson`)
- **Lombok** — `@Data`, `@RequiredArgsConstructor`, `@Slf4j` used throughout
- **JaCoCo** enforces minimum 80% line coverage
- Test data lives in `src/test/resources/testdata/` (valid/invalid YAML/JSON files and sample schemas)
- Tests use `@SpringBootTest` with `@ActiveProfiles("test")` and parameterized tests (`@CsvSource`, `@MethodSource`)

## Releasing

- Before releasing, run the `release-prep` skill (docs review, README `:version:`, changelog in `docs/modules/ROOT/pages/CHANGELOG.adoc`).
- **Every release ships a fresh Schema Store catalog (Alex, 10 Dec 2026):** run `scripts/refresh-catalog.sh` and commit `src/main/resources/schema-catalog.json` with the release prep, with a changelog line giving the new schema count.
- Trigger: `gh workflow run maven_release.yml --ref main -f releaseVersion=X.Y.Z -f nextVersion=X.Y.(Z+1)-SNAPSHOT` (no `branch` input).

## Profiling (jvmlens)

Benchmarks for large files (issue #32) — results and method in `docs/modules/ROOT/pages/performance.adoc`.

- Build on a JDK 17; newer JDKs skip Lombok until `annotationProcessorPaths` is set.
- `scripts/perf.sh build && scripts/perf.sh data` — jar, test classpath, 1/10/50 MB GeoJSON (valid + errors) in `target/perf/`.
- `scripts/perf.sh cold 3` (CLI wall + RSS), `scripts/perf.sh minheap` (smallest `-Xmx`), `scripts/perf-golden.sh <tag>` (all report formats; `diff -r` before/after to prove output is unchanged).
- Profile: `JVMLENS=<jvmlens.jar> scripts/perf.sh profile 10 errors json <tag>` runs `jvmlens bench` on `perf.ValidateDriver` with `-a org.alexmond.yaml.validator -a com.networknt.schema`; diff with `java -jar $JVMLENS analyze after.jfr -b before.jfr -a ...`.
- Exact bytes per file: run `perf.ValidateDriver` with `-Dperf.verbose=true -Dperf.repeat=5` (sampled JFR allocation over-weights single large arrays).
- Try a library fix without forking: compile the patched class and pass its directory as `EXTRA_CP`.

