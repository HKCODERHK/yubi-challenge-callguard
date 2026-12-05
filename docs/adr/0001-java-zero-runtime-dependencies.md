# ADR 1: Java 21 with zero runtime dependencies

**Status:** accepted

## Context
Yubi's backend runs on Java. The challenge fails a submission whose build is not reproducible. Every library is a version to pin, a supply-chain risk, and something to explain in the defence.

## Decision
The program uses only the JDK: records for data, `java.time` for call hours, `java.util.regex` for phrases, `ExecutorService` for parallelism, `com.sun.net.httpserver` for the API, and a small JSON parser of our own (`io/Json.java`, ~250 lines, strict RFC 8259 with a nesting limit). Libraries are used only for tests (JUnit 5.10.2, jqwik 1.8.4), pinned in `pom.xml`. Maven is pinned through the Maven Wrapper (3.9.9) and Docker base images by exact tag.

## Consequences
+ The jar runs anywhere Java 21 runs; nothing to resolve at run time.
+ Every line is ours to explain.
- We maintain a JSON parser. Mitigated by tests (broken inputs, hostile nesting, round-trip property test on random strings).
- No Spring Boot: fine for a batch auditor and a demo endpoint; a production service would likely move to Spring Boot for metrics, config and security.
