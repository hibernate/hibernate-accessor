# Hibernate Accessor

## What is it?

A library that provides efficient field/property access and instance creation for main Hibernate projects.

It provides a single API (`AccessorFactory`) with pluggable strategies for reading
and writing object state and for instantiating objects via constructors.

Requires Java 17 or later.

## Getting started

Add the core module to your project:

```xml
<dependency>
    <groupId>org.hibernate.accessor</groupId>
    <artifactId>hibernate-accessor</artifactId>
    <version>0.1.0</version>
</dependency>
```

The core module includes the reflection, lambda, method handle, and ClassFile API strategies.
The ClassFile factory generates bytecode at runtime. On Java 24 or later it uses the JDK's
`java.lang.classfile` API. On Java 17 through 23, add the SmallRye backport as a runtime dependency.

```xml
<dependency>
    <groupId>io.smallrye.classfile</groupId>
    <artifactId>jdk-classfile-backport</artifactId>
    <version>27</version>
    <scope>runtime</scope>
</dependency>
```

The ASM and ByteBuddy strategies are available through their own modules, which each bring in the core.

```xml
<!-- ASM-based strategy -->
<dependency>
    <groupId>org.hibernate.accessor</groupId>
    <artifactId>hibernate-accessor-asm</artifactId>
    <version>0.1.0</version>
</dependency>

<!-- ByteBuddy-based strategy -->
<dependency>
    <groupId>org.hibernate.accessor</groupId>
    <artifactId>hibernate-accessor-bytebuddy</artifactId>
    <version>0.1.0</version>
</dependency>
```

## Usage

### Obtaining a factory

Built-in strategies are available via static factory methods:

```java
// Reflection-based (simplest, no extra setup)
AccessorFactory factory = AccessorFactory.reflection();

// Method-handle-based (mostly better performance, requires a MethodHandles.Lookup)
AccessorFactory factory = AccessorFactory.methodHandle(MethodHandles.lookup());

// Lambda-based (better performance, requires a MethodHandles.Lookup)
AccessorFactory factory = AccessorFactory.lambda(MethodHandles.lookup());

// ClassFile API-based (generates bytecode at runtime)
AccessorFactory factory = AccessorFactory.classFile(MethodHandles.lookup());

// ASM-based (generates bytecode at runtime using ASM)
AccessorFactory factory = AsmAccessorFactory.factory(MethodHandles.lookup());

// ByteBuddy-based (same approach as ASM, using ByteBuddy's shaded ASM)
AccessorFactory factory = ByteBuddyAccessorFactory.factory(MethodHandles.lookup());
```

### Reading and writing fields

```java
Field nameField = Person.class.getDeclaredField("name");

ValueReader<?> reader = factory.valueReader(nameField);
ValueWriter writer = factory.valueWriter(nameField);

Person person = new Person();
writer.set(person, "Alice");

Object name = reader.get(person);  // "Alice"
```

### Reading and writing via getter/setter methods

```java
Method getter = Person.class.getDeclaredMethod("getName");
Method setter = Person.class.getDeclaredMethod("setName", String.class);

ValueReader<?> reader = factory.valueReader(getter);
ValueWriter writer = factory.valueWriter(setter);

writer.set(person, "Bob");
Object name = reader.get(person);  // "Bob"
```

### Bulk (multi-value) access

Read or write several members in a single call. Each member may be a `Field` or a getter/setter
`Method`, and values are read/written in the order the members are specified. The first argument is
the concrete class whose instances will be accessed; each member must be declared on that class or
one of its supertypes.

```java
Field name = Person.class.getDeclaredField("name");
Field age = Person.class.getDeclaredField("age");

MultiValueReader reader = factory.multiValueReader(Person.class, name, age);
MultiValueWriter writer = factory.multiValueWriter(Person.class, name, age);

writer.set(person, new Object[] { "Alice", 30 });

Object[] values = reader.get(person);  // { "Alice", 30 }
```

The ClassFile, ASM, and ByteBuddy factories use the same multi-value access behavior for both
[generation strategies](#strategies). When all members are declared on the supplied class, the
generated reader or writer accesses them directly. For inherited members, the generated reader or
writer dispatches through shared accessors for the declaring classes.

### Instantiating objects

```java
Constructor<Person> ctor = Person.class.getDeclaredConstructor();
Instantiator<Person> instantiator = factory.instantiator(ctor);

Person person = instantiator.create();
```

For constructors that take arguments:

```java
Constructor<Person> ctor = Person.class.getDeclaredConstructor(String.class, int.class);
Instantiator<Person> instantiator = factory.instantiator(ctor);

Person person = instantiator.create("Alice", 30);
```

## Configuration

Every factory method also accepts an `AccessorConfiguration`, which carries the
`MethodHandles.Lookup` along with additional properties:

```java
AccessorConfiguration configuration = new AccessorConfiguration(
        MethodHandles.lookup(),
        Map.of(AccessorConfiguration.DUMP_BYTECODE_DIR, "build/generated-accessors")
);

AccessorFactory factory = AsmAccessorFactory.factory(configuration);
```

Supported properties:

| Property | Constant | Purpose |
|---|---|---|
| `hibernate.accessor.lookup` | `AccessorConfiguration.LOOKUP` | The `MethodHandles.Lookup` used for access control. |
| `hibernate.accessor.access.context` | `AccessorConfiguration.ACCESS_CONTEXT` | Framework-owned access operations; its lookup takes precedence over `LOOKUP`. |
| `hibernate.accessor.bytecode.dump.dir` | `AccessorConfiguration.DUMP_BYTECODE_DIR` | Directory for dumping bytecode generated by the ClassFile, ASM, and ByteBuddy strategies. |

### Framework access context

Frameworks can supply an `AccessContext` using the constructor:

```java
AccessorConfiguration configuration = new AccessorConfiguration(new FrameworkAccess(), properties);
AccessorFactory factory = AccessorFactory.methodHandle(configuration);
// Also supported: AccessorFactory.reflection(configuration).
```

Implement the context **in the framework module**, so caller-sensitive JDK
operations execute with that module's identity:

```java
final class FrameworkAccess implements AccessContext {
    private final MethodHandles.Lookup lookup = MethodHandles.lookup();

    public MethodHandles.Lookup lookup() {
        return lookup;
    }

    public void ensureReads(Module target) {
        lookup.lookupClass().getModule().addReads(target);
    }

    public void makeAccessible(AccessibleObject member) {
        member.setAccessible(true);
    }
}
```

The context also governs reflection fallbacks. Entity packages need only be
opened to the framework module. Without a context, lookup-based factory calls
retain the existing `LookupAccess` implementation for JVM use.

## Strategies

| Strategy | Factory method | Mechanism | Notes |
|---|---|---|---|
| Reflection | `AccessorFactory.reflection()` | `java.lang.reflect` | Simplest. Shared singleton instance. |
| Lambda | `AccessorFactory.lambda(lookup)` | `LambdaMetafactory` | Better throughput after warm-up. Requires a `MethodHandles.Lookup` with appropriate access. |
| Method handle | `AccessorFactory.methodHandle(lookup)` | `java.lang.invoke.MethodHandle` | Better throughput than reflection. Requires a `MethodHandles.Lookup` with appropriate access. |
| ClassFile API | `AccessorFactory.classFile(lookup)` | ClassFile API bytecode generation | Included in the core module. Uses the SmallRye backport on Java 17–23. |
| ASM | `AsmAccessorFactory.factory(lookup)` | ASM bytecode generation | Requires `hibernate-accessor-asm`, which brings in `org.ow2.asm:asm`. |
| ByteBuddy | `ByteBuddyAccessorFactory.factory(lookup)` | ByteBuddy's shaded ASM | Requires `hibernate-accessor-bytebuddy`. |

The ClassFile, ASM, and ByteBuddy factories all accept a `MethodHandles.Lookup` and support
the same two runtime bytecode generation strategies.

### `BULK_SWITCH` (default)

Generates a shared accessor class per entity. Single-value readers, writers, and instantiators
delegate to it using field, method, or constructor indexes for `TABLESWITCH` dispatch.

### `PER_MEMBER`

Generates a dedicated class for each single-value reader or writer that accesses the field or
invokes the getter or setter directly. Constructor creation delegates to the shared fallback, which tries method handles first
and uses reflection if it cannot create a method-handle instantiator.

### Selecting a generation strategy

Set `hibernate.accessor.generation.strategy` in the `AccessorConfiguration` property map to
`BULK_SWITCH` or `PER_MEMBER`. Pass the configuration to the factory you use.

```java
AccessorConfiguration configuration = new AccessorConfiguration(
        MethodHandles.lookup(),
        Map.of("hibernate.accessor.generation.strategy", "PER_MEMBER")
);

AccessorFactory classFileFactory = AccessorFactory.classFile(configuration);
AccessorFactory asmFactory = AsmAccessorFactory.factory(configuration);
AccessorFactory byteBuddyFactory = ByteBuddyAccessorFactory.factory(configuration);
```

Each factory also has a typed configuration and a matching enum. The configuration classes
expose the property key as `GENERATION_STRATEGY`.

| Factory | Configuration | Enum |
|---|---|---|
| ClassFile API | `ClassFileAccessorConfiguration` | `ClassFileGenerationStrategy` |
| ASM | `AsmAccessorConfiguration` | `AsmGenerationStrategy` |
| ByteBuddy | `ByteBuddyAccessorConfiguration` | `ByteBuddyGenerationStrategy` |

## Ahead-of-time (AOT) generation

`hibernate-accessor-asm` exposes `org.hibernate.accessor.asm.aot.AsmAotGenerator`.
`hibernate-accessor-bytebuddy` exposes the equivalent `ByteBuddyAotGenerator` in
`org.hibernate.accessor.bytebuddy.aot`, generated from the same sources using shaded ASM.
These are build-time APIs, distinct from factories that generate accessors for already-loaded classes.
The ClassFile factory supports runtime generation only.

Chunk sizes can be configured at generation time with `new AsmAotGenerator(names, chunks)`
(or the equivalent Byte Buddy constructor). `AotChunkSizes` has independent `typeRead`,
`typeWrite`, `typeConstructor`, `memberRead`, `memberWrite`, `memberConstructor`, `typeLookup`,
and `memberLookup` components. The existing constructor uses `AotChunkSizes.DEFAULT`: 256
for integer dispatch and 500 for string lookups. All sizes must be positive. Member constructor
size is a conversion budget divided by the largest constructor arity (minimum 1), preserving
argument-aware splitting. Large sizes may exceed JVM bytecode limits for a given model.
Use the same generator configuration for host emission and generated implementations.

See [AOT dispatch benchmarks](performance/benchmark-aot/README.md) for fixed-workload chunk
sweeps, configurable entity/field counts, and HotSpot inlining diagnostics.

Pass an ordered list of `AotRegistration` to `generateClasses(registrations, withFallback)`.
Register each declaring type once. Its position is its class index in the factory and shared
implementations. Choose the registration according to where its dispatch methods belong:

* `AotTypeMetadata` identifies a transformed host. The host visitor receives the selected
  members and injects dispatch methods with access to private members. For a non-public host,
  package the forwarding bridge named by `host.dispatchTarget()` with the host.
* `AotPublicDispatcherRegistration` identifies a public class or interface by binary name,
  interface flag, and descriptor-based sets of declared readers, writers, and constructors.
  It emits a dispatcher alongside the factory. For example, register `java.lang.String` and
  the constructor descriptor `([C)V` to call `String(char[])` without opening `java.lang`.
  The caller ensures that each requested member is public, methods and fields are instance
  members, fields selected for writing are non-final, and constructors belong to concrete
  classes. The dispatcher must be able to resolve and access the target and signature types
  through its runtime classloader and module. Unregistered members follow the configured fallback.

`GenerationNames` supplies binary names for the factory and the shared reader, writer and
instantiator. The returned map contains class bytes keyed by binary name. Package the shared
implementations, factory and public dispatchers together. Individual `generateBridge`,
`generateReader`, `generateWriter`, `generateInstantiator` and `generateFactory` methods are
available for integrations that publish transformed-host pieces separately.

`emitHostMethods(visitor, host, readers, writers, constructors)`
adds lookup and dispatch methods before the downstream visitor's `visitEnd`; use a writer that
computes stack frames and maxima. Member indexes use a consistent sorted order. Accessors dispatch
first by host index, then by member index inside the transformed host, allowing private member access.

When using the low-level generator, the caller owns member discovery, final-field filtering, enhancement ordering, class definition,
module permissions and lifecycle. Resolve registrations against the final transformed bytecode before
emitting host methods. Do not supply writers for fields that remain final. Keep host-side bridges in their host's
runtime package and classloader. Injected public methods expose registered private members; this API
is for trusted framework integration and does not establish module reads or exports.

Generate hosts, bridges, dispatchers, shared implementations and factories as a consistent set.
When upgrading from 0.1.x to 0.2, regenerate all AOT artifacts, including previously transformed hosts.
If a generated factory detects an incompatible format, it throws `IncompatibleAotFormatException`
even when fallback is configured. Older artifacts without the required entry points can fail with linkage errors.

The [AOT architecture](design/aot/architecture.adoc) explains member lookup, classloader identity
and how applications can share a parent-loaded host even when their class indexes differ.

Initialize the generated factory with `create()`, or `create(AccessorFactory fallback)` when fallback
generation is enabled. Both are first-call-wins: the factory is a singleton initialized under double-checked
locking, so only the first call builds it and honours the `fallback` it was given. Later calls return that
same instance and silently discard their own `fallback` argument, and there is no way to replace it afterwards.
Install the intended fallback on the first call, before anything else can request the factory.

Generated code depends on the JDK, the core `hibernate-accessor` artifact (including its validation
SPI) and registered application classes. It has no dependency on ASM, Byte Buddy, or either generator
artifact: those dependencies can be removed after augmentation. Generation uses descriptors and does not load the registered types.

Single-member writers and constructors support the library's primitive widening rules; narrowing
is rejected and constructor argument counts are checked. Both multi-value methods deliberately throw
`MultiValueAccessorGenerationException`, even when a fallback factory is supplied. Bulk AOT access
is deferred to a separate design.

The directory processors are internal build and test support. See the [testing guide](design/testing/architecture.adoc)
for AOT preparation, coverage and Gradle commands.

## Further reading

For contributors, the [design guide](design/README.adoc) covers architecture, implementation decisions and testing.

- [The quest for reflection-free access (Part 1)](https://in.relation.to/2026/10/22/quest-for-reflection-free-access/)
  explains why Hibernate Accessor was created and why existing JDK APIs did not meet its requirements.
- [A peek behind the curtain of modern runtime codegen (Part 2)](https://in.relation.to/2026/10/28/peek-behind-the-curtain-of-accessor-codegen/)
  covers the runtime bytecode-generation approach used by several Hibernate Accessor strategies.
