# Working on Hibernate Accessor

Start with the [design index](design/README.adoc) and the [change impact matrix](design/architecture.adoc#impact).
Read the specification for each area your change affects and any accepted design for the feature.

- For API or behaviour changes, trace acquisition and invocation separately across the applicable factories. Check [shared contracts](design/architecture.adoc) before treating an implementation difference as intentional.
- For [runtime generation](design/runtime-generation/architecture.adoc), compare both strategies in the shared ASM sources and the independent ClassFile implementation. Review dependencies introduced by emitted instructions, including failure paths.
- For [AOT](design/aot/architecture.adoc), trace a registration through generation, packaging, lookup and invocation. Check [classloader visibility](design/aot/architecture.adoc#visibility) for every new reference.
- Follow the [exception and logging conventions](design/architecture.adoc#diagnostics) for new diagnostics.
- Use the [testing guide](design/testing/architecture.adoc) to select runners and regression coverage. Verify which path ran when fallback could mask a failure.

## Review AOT compatibility

When changing AOT generation or a core contract used by generated code, follow the [format compatibility rules](design/aot/architecture.adoc#compatibility).

1. During planning, assess the runtime API and dispatch protocol independently. State which versions or supported ranges should change and why, including when neither needs a change. If a bump or range change may be needed, agree on it with the maintainer before implementation.
2. After implementation, compare the emitted code and core contracts with the previous behaviour. Verify both decisions against the actual changes, including any decision to keep versions and ranges unchanged. If the impact differs from the plan, revisit it with the maintainer before finalizing.

## Edit the source of truth

- Edit `hibernate-accessor-asm/src/shared/java` for shared ASM and Byte Buddy generation. Edit the ASM AOT tests for the derived Byte Buddy suite.
- Edit `hibernate-accessor/src/classfile/java` for both ClassFile variants. Leave generated outputs under `build/` to Gradle.
- Use the Gradle wrapper with JDK 25. Java compilation runs Spotless automatically. Review the diff for incidental formatting changes. The [build conventions](buildSrc/src/main/groovy/code-quality.gradle) define the Java formatting and checks.

## Preserve design decisions

Follow the [document lifecycle](design/README.adoc) when a change affects architecture.
Link to the authoritative rule and record the reason for a decision where it belongs.
Ask maintainers when intent is unclear or a requested change conflicts with established requirements.
Keep historical evidence, current limitations and proposals distinct.
