package org.hibernate.accessor.asm.aot;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Build-time emission for entity-injected accessors with host/member double dispatch.
 * This generator neither discovers members nor defines classes. Callers select readers and writers;
 * the host visitor makes requested fields writable and emits host methods after enhancement.
 * Generated code needs core accessor APIs, but no ASM or generator classes.
 * Public dispatch methods expose registered members; callers own classloader and module access.
 */
public final class AsmAotGenerator {
	private final GenerationNames names;
	private final AotChunkSizes chunks;

	public AsmAotGenerator(GenerationNames names) {
		this( names, AotChunkSizes.DEFAULT );
	}

	/** Uses the supplied sizes for host emission, shared implementations and factory lookup. */
	public AsmAotGenerator(GenerationNames names, AotChunkSizes chunks) {
		this.names = Objects.requireNonNull( names );
		this.chunks = Objects.requireNonNull( chunks );
	}

	/**
	 * Visits an existing host, removes final from its requested field writers, and emits dispatch and lookup
	 * methods at visitEnd. Fields must be declared by the host; record fields cannot have writers.
	 * Reader methods must take no parameters and return a value; writer methods must take exactly one
	 * parameter; every method's returnDescriptor must agree with its descriptor.
	 * The downstream writer must compute frames/maxima for generated methods. Input metadata is copied; enhanced method
	 * readers can be supplied through {@link AotHostClassVisitor#addMethodReader} before visitEnd.
	 */
	public AotHostClassVisitor hostVisitor(ClassVisitor visitor, AotTypeMetadata host, Set<AotMemberMetadata> readers,
			Set<AotMemberMetadata> writers, Set<AotConstructorMetadata> constructors) {
		validateReaders( host, readers );
		validateWriters( host, writers );
		return new AotHostClassVisitor( this, visitor, host, readers, writers, constructors );
	}

	/** Emits methods before the downstream visitor's visitEnd. The writer must compute frames/maxima.
	 * Members are sorted once for matching dispatch and lookup indexes; caller collections are not mutated.
	 * This low-level emitter does not transform field declarations; use {@link #hostVisitor} when transforming
	 * an existing class. Fields must be declared by the host and writable fields must already be non-final.
	 * Reader and writer methods are validated for arity and descriptor consistency as in {@link #hostVisitor}.
	 */
	public void emitHostMethods(ClassVisitor visitor, AotTypeMetadata host, Set<AotMemberMetadata> readers,
			Set<AotMemberMetadata> writers, Set<AotConstructorMetadata> constructors) {
		validateReaders( host, readers );
		validateWriters( host, writers );
		new HostEmitter( visitor, host, readers, writers, constructors, chunks ).emit( host.declaringClass() );
	}

	/**
	 * Rejects reader registrations the read dispatch cannot emit. generateReadSwitch pushes the
	 * receiver, invokes the member and returns its value unconditionally, so a void getter or a
	 * getter taking parameters would only fail as a VerifyError when the application's own entity
	 * class is loaded, far from the build step that registered it. Checking here keeps the failure
	 * local to the caller that supplied the metadata.
	 */
	private static void validateReaders(AotTypeMetadata host, Set<AotMemberMetadata> readers) {
		for ( AotMemberMetadata member : readers ) {
			if ( member instanceof AotFieldMetadata fm ) {
				validateFieldHost( host, fm );
			}
			else if ( member instanceof AotMethodMetadata mm ) {
				validateMethodDescriptor( host, mm );
				if ( "V".equals( mm.returnDescriptor() ) ) {
					throw new IllegalArgumentException( "Reader method " + member( mm ) + " registered for accessor host "
							+ host.host() + " must return a value, but returns void" );
				}
				int parameters = Type.getArgumentTypes( mm.descriptor() ).length;
				if ( parameters != 0 ) {
					throw new IllegalArgumentException( "Reader method " + member( mm ) + " registered for accessor host "
							+ host.host() + " must take no parameters, but takes " + parameters );
				}
			}
			else {
				throw new IllegalStateException( "Unexpected member metadata: " + member.getClass() );
			}
		}
	}

	/**
	 * Rejects writer registrations the write dispatch cannot emit. generateWriteSwitch reads the
	 * single parameter type without checking arity, so a zero-argument setter fails inside the
	 * generator with an ArrayIndexOutOfBoundsException naming no member, and a setter taking two or
	 * more arguments is a VerifyError at entity-class load time. Both become build errors here.
	 */
	private static void validateWriters(AotTypeMetadata host, Set<AotMemberMetadata> writers) {
		for ( AotMemberMetadata member : writers ) {
			if ( member instanceof AotFieldMetadata fm ) {
				validateFieldHost( host, fm );
			}
			else if ( member instanceof AotMethodMetadata mm ) {
				validateMethodDescriptor( host, mm );
				int parameters = Type.getArgumentTypes( mm.descriptor() ).length;
				if ( parameters != 1 ) {
					throw new IllegalArgumentException( "Writer method " + member( mm ) + " registered for accessor host "
							+ host.host() + " must take exactly one parameter, but takes " + parameters );
				}
			}
			else {
				throw new IllegalStateException( "Unexpected member metadata: " + member.getClass() );
			}
		}
	}

	/** Fields are accessed through the host itself, so an inherited or foreign field cannot be registered here. */
	private static void validateFieldHost(AotTypeMetadata host, AotFieldMetadata field) {
		if ( !host.host().equals( field.declaringClass() ) ) {
			throw new IllegalArgumentException( "Field " + field.declaringClass() + "#" + field.name()
					+ " must use its declaring class as accessor host, not " + host.host() );
		}
	}

	/** returnDescriptor denormalizes the descriptor's return type; emission trusts it for boxing and popping. */
	private static void validateMethodDescriptor(AotTypeMetadata host, AotMethodMetadata method) {
		String expected = Type.getReturnType( method.descriptor() ).getDescriptor();
		if ( !expected.equals( method.returnDescriptor() ) ) {
			throw new IllegalArgumentException( "Method " + member( method ) + " registered for accessor host "
					+ host.host() + " declares return descriptor " + method.returnDescriptor()
					+ ", but its descriptor returns " + expected );
		}
	}

	private static String member(AotMethodMetadata method) {
		return method.declaringClass() + "#" + method.name() + " " + method.descriptor();
	}

	/** Generates classes keyed by binary name, using registration order for class indexes.
	 * Package bridges for non-public transformed hosts with their hosts. Package public dispatchers,
	 * the three shared implementations and the factory together.
	 * The factory exposes create(), or create(AccessorFactory) when fallback is enabled.
	 * Both are first-call-wins: the singleton is built by whichever call finds it uninitialized, and
	 * later calls return it unchanged, discarding any fallback they were given. Install the intended
	 * fallback on the first call; there is no way to replace it afterwards.
	 * Both multi-value factory methods throw MultiValueAccessorGenerationException.
	 */
	public Map<String, byte[]> generateClasses(List<? extends AotRegistration> registrations, boolean withFallback) {
		registrations = List.copyOf( registrations );
		var occupied = new HashSet<String>();
		for ( var registration : registrations ) {
			if ( !occupied.add( registration.declaringClass() ) ) {
				throw new IllegalArgumentException( "Duplicate accessor target: " + registration.declaringClass() );
			}
		}
		for ( var name : List.of( names.reader(), names.writer(), names.instantiator(), names.factory() ) ) {
			reserveOutput( occupied, name );
		}
		for ( var registration : registrations ) {
			if ( registration instanceof AotTypeMetadata host && host.needsBridge() ) {
				reserveOutput( occupied, host.dispatchTarget() );
			}
		}
		List<DispatchTarget> targets = new ArrayList<>( registrations.size() );
		Map<String, byte[]> output = new LinkedHashMap<>();
		int index = 0;
		for ( var registration : registrations ) {
			if ( registration instanceof AotTypeMetadata host ) {
				targets.add( DispatchTarget.transformed( host ) );
				if ( host.needsBridge() ) {
					output.put( host.dispatchTarget(), generateBridge( host ) );
				}
			}
			else if ( registration instanceof AotPublicDispatcherRegistration dispatcher ) {
				String owner;
				do {
					owner = names.factory() + "$PublicDispatcher" + index++;
				} while ( !occupied.add( owner ) );
				output.put( owner, generatePublicDispatcher( owner, dispatcher ) );
				targets.add( new DispatchTarget( dispatcher.declaringClass(), true, owner, false ) );
			}
		}
		var impl = new SingleImplGenerator( names, chunks );
		output.put( names.reader(), impl.generateReaderImpl( targets ) );
		output.put( names.writer(), impl.generateWriterImpl( targets ) );
		output.put( names.instantiator(), impl.generateInstantiatorImpl( targets ) );
		output.put( names.factory(), emitFactory( targets, withFallback ) );
		return output;
	}

	private static void reserveOutput(Set<String> occupied, String name) {
		if ( !occupied.add( name ) ) {
			throw new IllegalArgumentException( "Generated class collides with another class: " + name );
		}
	}

	private byte[] generatePublicDispatcher(String name, AotPublicDispatcherRegistration registration) {
		var writer = new ClassWriter( ClassWriter.COMPUTE_FRAMES );
		writer.visit( GeneratorConstants.GENERATED_CLASS_VERSION, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER | Opcodes.ACC_SYNTHETIC,
				GenerationUtil.fqcnToName( name ), null, "java/lang/Object", null );
		new HostEmitter( writer, name, false, registration.readers(), registration.writers(), registration.constructors(), chunks )
				.emit( registration.declaringClass() );
		writer.visitEnd();
		return writer.toByteArray();
	}

	/** Emits a public bridge. Define it alongside the host, using host.dispatchTarget() as its name. */
	public byte[] generateBridge(AotTypeMetadata host) {
		if ( !host.needsBridge() ) {
			throw new IllegalArgumentException( "A public host does not need a bridge: " + host.host() );
		}
		return new BridgeGenerator().generate( host.host(), host.isInterface() );
	}

	/** Emits the shared reader implementation using the configured binary name. */
	public byte[] generateReader(List<AotTypeMetadata> hosts) {
		return new SingleImplGenerator( names, chunks ).generateReaderImpl( dispatchTargets( hosts ) );
	}

	/** Emits the shared writer implementation using the configured binary name. */
	public byte[] generateWriter(List<AotTypeMetadata> hosts) {
		return new SingleImplGenerator( names, chunks ).generateWriterImpl( dispatchTargets( hosts ) );
	}

	/** Emits the shared instantiator implementation using the configured binary name. */
	public byte[] generateInstantiator(List<AotTypeMetadata> hosts) {
		return new SingleImplGenerator( names, chunks ).generateInstantiatorImpl( dispatchTargets( hosts ) );
	}

	/** Emits the factory alone; callers must also install its host methods, bridges and implementations.
	 * The generated create(), or create(AccessorFactory) when fallback is enabled, is first-call-wins:
	 * only the first call constructs the singleton and honours its fallback argument; later calls
	 * return the existing instance and discard theirs.
	 */
	public byte[] generateFactory(List<AotTypeMetadata> hosts, boolean withFallback) {
		return emitFactory( dispatchTargets( hosts ), withFallback );
	}

	private static List<DispatchTarget> dispatchTargets(List<AotTypeMetadata> hosts) {
		return hosts.stream().map( DispatchTarget::transformed ).toList();
	}

	private byte[] emitFactory(List<DispatchTarget> targets, boolean withFallback) {
		return new FactoryGenerator( names, chunks.typeLookup(), targets ).generate( withFallback );
	}

}
