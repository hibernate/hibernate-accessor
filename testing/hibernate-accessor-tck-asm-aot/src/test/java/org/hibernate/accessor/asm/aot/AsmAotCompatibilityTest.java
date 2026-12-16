package org.hibernate.accessor.asm.aot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hibernate.accessor.asm.aot.AsmAotClassLoaderTest.generate;
import static org.hibernate.accessor.asm.aot.AsmAotClassLoaderTest.loader;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;

import org.hibernate.accessor.AccessorFactory;
import org.hibernate.accessor.IncompatibleAotFormatException;
import org.hibernate.accessor.spi.AotCompatibility;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class AsmAotCompatibilityTest implements Opcodes {
	private static final List<String> HOSTS = List.of( "identity.AaAa", "identity.AaBB", "identity.BBAa", "identity.BBBB" );
	private static final String MARKER = "$$__hibernateAccessor_dispatchVersion";
	private static final GenerationNames NAMES = new GenerationNames( "generated.Factory", "generated.Reader",
			"generated.Writer", "generated.Instantiator" );

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void incompatibleRuntimePreventsPublication(boolean fallback) throws Exception {
		for ( int version : List.of( 0, 99 ) ) {
			var classes = generate( 256, fallback );
			classes.compute( NAMES.factory(), (name, bytes) -> changeVersion( bytes, version ) );
			var factory = loader( classes ).loadClass( NAMES.factory() );
			// A second attempt must still run verification, with no failed singleton cached.
			for ( int attempt = 0; attempt < 2; attempt++ ) {
				assertThatThrownBy( () -> create( factory, fallback ) )
						.hasCauseInstanceOf( IncompatibleAotFormatException.class )
						.cause().hasMessageContainingAll( "runtime", NAMES.factory(), Integer.toString( version ), "Regenerate" );
			}
		}
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 256 })
	void incompatibleHostsNeverReachLookupOrFallback(int chunkSize) throws Exception {

		for ( boolean fallback : List.of( false, true ) ) {
			var classes = generate( chunkSize, fallback );
			// Leave the bridges intact. They must report the version of the host they forward to.
			for ( String name : HOSTS ) {
				classes.compute( name, (key, bytes) -> changeVersion( bytes, 99 ) );
			}
			ClassLoader foreign = loader( classes );
			ClassLoader application = loader( classes );
			var factory = create( application.loadClass( NAMES.factory() ), fallback );
			for ( String name : HOSTS ) {
				Class<?> host = application.loadClass( name );
				var other = foreign.loadClass( name ).getDeclaredMethod( "get" );
				if ( fallback ) {
					assertThat( factory.valueReader( other ) ).isNotNull();
				}
				else {
					assertThatThrownBy( () -> factory.valueReader( other ) ).isInstanceOf( UnsupportedOperationException.class );
				}
				assertMismatch( () -> factory.valueReader( host.getDeclaredMethod( "get" ) ), name );
				assertMismatch( () -> factory.valueWriter( host.getDeclaredMethod( "set", Object.class ) ), name );
				if ( !host.isInterface() ) {
					assertMismatch( () -> factory.valueReader( host.getDeclaredField( "value" ) ), name );
					assertMismatch( () -> factory.valueWriter( host.getDeclaredField( "value" ) ), name );
					assertMismatch( () -> factory.instantiator( host.getDeclaredConstructor() ), name );
				}
			}
		}
	}

	private static void assertMismatch(ThrowingCallable operation, String name) {
		assertThatThrownBy( operation ).isInstanceOf( IncompatibleAotFormatException.class )
				.hasMessageContainingAll( "dispatch", name, "99", "Regenerate" );
	}

	@Test
	void hostsAndBridgesReportTheirFormatWithoutCore() throws Exception {
		var hosts = generate( 256, false );
		hosts.keySet().removeIf( name -> name.startsWith( "generated." ) );
		var isolated = loader( hosts, ClassLoader.getPlatformClassLoader() );
		assertThatThrownBy( () -> isolated.loadClass( AotCompatibility.class.getName() ) )
				.isInstanceOf( ClassNotFoundException.class );
		for ( String name : HOSTS ) {
			Class<?> host = isolated.loadClass( name );
			Class<?> owner = Modifier.isPublic( host.getModifiers() )
					? host
					: isolated.loadClass( BridgeGenerator.bridgeFqcn( name ) );
			var marker = owner.getDeclaredMethod( MARKER, Class.class );
			assertThat( marker.invoke( null, host ) ).isEqualTo( GeneratorConstants.DISPATCH_VERSION );
			assertThat( marker.invoke( null, Object.class ) ).isEqualTo( 0 );
		}
	}

	@Test
	void publicDispatcherChecksTheRegisteredClassEvenOnAMiss() throws Exception {
		var generator = new AsmAotGenerator( NAMES );
		var registration = new AotPublicDispatcherRegistration( "java.lang.String", false, Set.of(), Set.of(), Set.of() );
		var classes = generator.generateClasses( List.of( registration ), true );
		String owner = classes.keySet().stream().filter( name -> name.contains( "$PublicDispatcher" ) ).findFirst().orElseThrow();
		var marker = loader( classes ).loadClass( owner ).getDeclaredMethod( MARKER, Class.class );
		assertThat( marker.isSynthetic() ).isTrue();
		assertThat( marker.invoke( null, String.class ) ).isEqualTo( GeneratorConstants.DISPATCH_VERSION );
		assertThat( marker.invoke( null, Object.class ) ).isEqualTo( 0 );
		classes.compute( owner, (name, bytes) -> changeVersion( bytes, 99 ) );
		var factory = create( loader( classes ).loadClass( NAMES.factory() ), true );
		assertMismatch( () -> factory.valueReader( String.class.getMethod( "length" ) ), String.class.getName() );
	}

	@Test
	void dispatchRangeIsInclusiveAndZeroIsAlwaysReserved() {
		for ( int version : List.of( 2, 3, 4 ) ) {
			AotCompatibility.verifyDispatch( String.class, version, 2, 4 );
		}
		for ( int version : List.of( 1, 5 ) ) {
			assertThatThrownBy( () -> AotCompatibility.verifyDispatch( String.class, version, 2, 4 ) )
					.isInstanceOf( IncompatibleAotFormatException.class )
					.hasMessageContainingAll( "java.lang.String", "version " + version, "2 through 4" );
		}
		assertThatThrownBy( () -> AotCompatibility.verifyDispatch( String.class, 0, 0, 1 ) )
				.isInstanceOf( IncompatibleAotFormatException.class ).hasMessageContaining( "different declaring class" );
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void missingMarkerCannotBorrowSuperclassVersion(boolean inherited) throws Exception {
		var parent = new AotTypeMetadata( "identity", "identity.AaAa", "identity.AaAa", true, false );
		var child = new AotTypeMetadata( "identity", "identity.Child", "identity.Child", true, false );
		var generator = new AsmAotGenerator( NAMES );
		var classes = generator.generateClasses( List.of( parent, child ), true );
		classes.put( parent.host(), generate( 256, false ).get( parent.host() ) );

		// Simulate a regression that omits only the child's marker, leaving its own lookup intact.
		var writer = new ClassWriter( ClassWriter.COMPUTE_FRAMES );
		String base = inherited ? "identity/AaAa" : "java/lang/Object";
		writer.visit( V17, ACC_PUBLIC, "identity/Child", null, base, null );
		writer.visitField( ACC_PUBLIC, "childValue", "I", null, null ).visitEnd();
		var ctor = writer.visitMethod( ACC_PUBLIC, "<init>", "()V", null, null );
		ctor.visitCode();
		ctor.visitVarInsn( ALOAD, 0 );
		ctor.visitMethodInsn( INVOKESPECIAL, base, "<init>", "()V", false );
		ctor.visitInsn( RETURN );
		ctor.visitMaxs( 0, 0 );
		ctor.visitEnd();
		generator.emitHostMethods( new ClassVisitor( ASM9, writer ) {
			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
				return name.equals( MARKER )
						? new MethodVisitor( ASM9 ) {}
						: super.visitMethod( access, name, descriptor, signature, exceptions );
			}
		}, child, Set.of( new AotFieldMetadata( "childValue", "I", true, child.host() ) ), Set.of(), Set.of() );
		writer.visitEnd();
		classes.put( child.host(), writer.toByteArray() );

		var application = loader( classes );
		var factory = create( application.loadClass( NAMES.factory() ), true );
		var type = application.loadClass( child.host() );
		var field = type.getDeclaredField( "childValue" );
		if ( inherited ) {
			assertThatThrownBy( () -> factory.valueReader( field ) )
					.isInstanceOf( IncompatibleAotFormatException.class )
					.hasMessageContainingAll( child.host(), "different declaring class" );
			var parentField = type.getSuperclass().getDeclaredField( "value" );
			Object instance = type.getConstructor().newInstance();
			factory.valueWriter( parentField ).set( instance, "inherited" );
			assertThat( factory.valueReader( parentField ).get( instance ) ).isEqualTo( "inherited" );
		}
		else {
			assertThatThrownBy( () -> factory.valueReader( field ) )
					.isInstanceOf( NoSuchMethodError.class ).hasMessageContaining( MARKER );
		}
	}

	private static boolean initialized;

	public static class LazyHost {
		public int value;

		static {
			initialized = true;
		}

		public static int $$__hibernateAccessor_dispatchVersion(Class<?> declaringClass) {
			return 99;
		}
	}

	@Test
	void factoryCreationDoesNotInitializeHosts() throws Exception {
		String name = LazyHost.class.getName();
		var host = new AotTypeMetadata( LazyHost.class.getPackageName(), name, name, true, false );
		var classes = new AsmAotGenerator( NAMES ).generateClasses( List.of( host ), false );
		var factory = create( loader( classes ).loadClass( NAMES.factory() ), false );
		assertThat( initialized ).isFalse();
		assertMismatch( () -> factory.valueReader( LazyHost.class.getField( "value" ) ), name );
		assertThat( initialized ).isTrue();
	}

	private static AccessorFactory create(Class<?> factory, boolean withFallback) throws Exception {
		return (AccessorFactory) ( withFallback
				? factory.getMethod( "create", AccessorFactory.class ).invoke( null, AccessorFactory.reflection( MethodHandles.lookup() ) )
				: factory.getMethod( "create" ).invoke( null ) );
	}

	// Simulate separately generated artifacts without keeping old generators on the test classpath.
	private static byte[] changeVersion(byte[] bytes, int version) {
		ClassWriter writer = new ClassWriter( 0 );
		new ClassReader( bytes ).accept( new ClassVisitor( ASM9, writer ) {
			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
				var method = super.visitMethod( access, name, descriptor, signature, exceptions );
				return new MethodVisitor( ASM9, method ) {
					@Override
					public void visitInsn(int opcode) {
						if ( name.equals( MARKER ) && opcode == IRETURN ) {
							super.visitInsn( POP );
							super.visitLdcInsn( version );
						}
						super.visitInsn( opcode );
					}

					@Override
					public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean itf) {
						if ( method.equals( "verifyRuntime" ) ) {
							super.visitInsn( POP );
							super.visitLdcInsn( version );
						}
						super.visitMethodInsn( opcode, owner, method, desc, itf );
					}
				};
			}
		}, 0 );
		return writer.toByteArray();
	}
}
