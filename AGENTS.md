# Working on Hibernate Accessor

Start with the [design index](design/README.adoc) and the [change impact matrix](design/architecture.adoc#impact).
Read the specification for each area your change affects and any accepted design for the feature.

- For API or behaviour changes, trace acquisition and invocation separately across the applicable factories. Check [shared contracts](design/architecture.adoc) before treating an implementation difference as intentional.
- For [runtime generation](design/runtime-generation/architecture.adoc), compare both strategies in the shared ASM sources and the independent ClassFile implementation. Review dependencies introduced by emitted instructions, including failure paths.
- For [AOT](design/aot/architecture.adoc), trace a registration through generation, packaging, lookup and invocation. Check [classloader visibility](design/aot/architecture.adoc#visibility) for every new reference and review compatibility both with core and between separately generated pieces.
- Follow the [exception and logging conventions](design/architecture.adoc#diagnostics) for new diagnostics.
- Use the [testing guide](design/testing/architecture.adoc) to select runners and regression coverage. Verify which path ran when fallback could mask a failure.

## Edit the source of truth

- Edit `hibernate-accessor-asm/src/shared/java` for shared ASM and Byte Buddy generation. Edit the ASM AOT tests for the derived Byte Buddy suite.
- Edit `hibernate-accessor/src/classfile/java` for both ClassFile variants. Leave generated outputs under `build/` to Gradle.
- Use the Gradle wrapper with JDK 25. Java compilation runs Spotless automatically. Review the diff for incidental formatting changes. The [build conventions](buildSrc/src/main/groovy/code-quality.gradle) define the Java formatting and checks.

## Preserve design decisions

Follow the [document lifecycle](design/README.adoc) when a change affects architecture.
Link to the authoritative rule and record the reason for a decision where it belongs.
Ask maintainers when intent is unclear or a requested change conflicts with established requirements.
Keep historical evidence, current limitations and proposals distinct.
