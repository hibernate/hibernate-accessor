package org.hibernate.accessor.asm.aot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.GENERATED_CLASS_VERSION;

import java.io.File;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import javax.tools.ToolProvider;

import org.hibernate.accessor.AccessorFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

public class AsmAotGeneratorTest {
	@TempDir
	Path temporary;

	@ParameterizedTest
	@ValueSource(ints = { 256, 64 })
	void generatedCodeRunsWithoutGeneratorDependencies(int chunkSize) throws Exception {
		Path hosts = temporary.resolve( "hosts" );
		Path application = temporary.resolve( "application" );
		GenerationNames names = new GenerationNames( "generated.Factory", "generated.Reader", "generated.Writer",
				"generated.Instantiator" );
		AsmAotGenerator generator = new AsmAotGenerator( names,
				new AotChunkSizes( chunkSize, chunkSize, chunkSize, chunkSize, chunkSize, chunkSize, 500, 500 ) );
		List<AotRegistration> types = new ArrayList<>( publicDispatchers() );
		for ( Class<?> bean : List.of( AotBean.class, PackageBean.class ) ) {
			AotTypeMetadata type = new AotTypeMetadata( bean.getPackageName(), bean.getName(), bean.getName(),
					Modifier.isPublic( bean.getModifiers() ), false );
			Set<AotMemberMetadata> readers = new HashSet<>(), writers = new HashSet<>();
			Set<AotConstructorMetadata> constructors = new HashSet<>();
			for ( var field : bean.getDeclaredFields() ) {
				if ( Modifier.isStatic( field.getModifiers() ) )
					continue;
				AotFieldMetadata member = new AotFieldMetadata( field.getName(), Type.getDescriptor( field.getType() ),
						field.getType().isPrimitive(), bean.getName() );
				readers.add( member );
				if ( !Modifier.isFinal( field.getModifiers() ) )
					writers.add( member );
			}
			for ( var method : bean.getDeclaredMethods() ) {
				boolean getter = method.getParameterCount() == 0 && method.getReturnType() != void.class;
				boolean setter = method.getParameterCount() == 1;
				if ( !getter && !setter )
					continue;
				Class<?> value = getter ? method.getReturnType() : method.getParameterTypes()[0];
				AotMethodMetadata member = new AotMethodMetadata( method.getName(), Type.getMethodDescriptor( method ),
						value.isPrimitive(), bean.getName(), false, Type.getDescriptor( method.getReturnType() ) );
				( getter ? readers : writers ).add( member );
			}
			for ( var ctor : bean.getDeclaredConstructors() ) {
				List<AotParameterMetadata> parameters = new ArrayList<>();
				for ( Class<?> parameter : ctor.getParameterTypes() )
					parameters.add( new AotParameterMetadata( "arg",
							Type.getDescriptor( parameter ), parameter.isPrimitive() ) );
				constructors.add( new AotConstructorMetadata( bean.getName(), bean.getName(), Type.getConstructorDescriptor( ctor ), parameters ) );
			}
			ClassWriter writer = new ClassWriter( ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS );
			new ClassReader( bytes( bean ) ).accept( generator.hostVisitor( writer, type, readers, writers, constructors ), 0 );
			write( hosts, bean.getName(), writer.toByteArray() );
			types.add( type );
		}
		// A few large hosts cover member chunking; the rest cover class/factory chunking cheaply.
		for ( int index = 0; index <= 1000; index++ ) {
			String name = "fixtures.Bean" + index;
			AotTypeMetadata type = new AotTypeMetadata( "fixtures", name, name, true, false );
			ClassWriter writer = new ClassWriter( ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS );
			writer.visit( GENERATED_CLASS_VERSION, Opcodes.ACC_PUBLIC, name.replace( '.', '/' ), null, "java/lang/Object", null );
			var ctor = writer.visitMethod( Opcodes.ACC_PUBLIC, "<init>", "()V", null, null );
			ctor.visitCode();
			ctor.visitVarInsn( Opcodes.ALOAD, 0 );
			ctor.visitMethodInsn( Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false );
			ctor.visitInsn( Opcodes.RETURN );
			ctor.visitMaxs( 0, 0 );
			ctor.visitEnd();
			Set<AotMemberMetadata> fields = new HashSet<>();
			int count = Set.of( 0, 499, 500, 999, 1000 ).contains( index ) ? 1001 : 1;
			for ( int member = 0; member < count; member++ ) {
				writer.visitField( Opcodes.ACC_PUBLIC, "f" + member, "J", null, null ).visitEnd();
				fields.add( new AotFieldMetadata( "f" + member, "J", true, name ) );
			}
			generator.emitHostMethods( writer, type, fields, fields, Set.of() );
			writer.visitEnd();
			write( hosts, name, writer.toByteArray() );
			types.add( type );
		}
		// Constructor cases can contain many widening conversions, unlike a single field write.
		String constructorHost = "fixtures.Constructors";
		AotTypeMetadata constructorType = new AotTypeMetadata( "fixtures", constructorHost, constructorHost, true, false );
		ClassWriter constructorWriter = new ClassWriter( ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS );
		constructorWriter.visit( GENERATED_CLASS_VERSION, Opcodes.ACC_PUBLIC, "fixtures/Constructors", null, "java/lang/Object", null );
		Set<AotConstructorMetadata> overloads = new HashSet<>();
		for ( int arity = 0; arity <= 120; arity++ ) {
			String descriptor = "(" + "D".repeat( arity ) + ")V";
			var method = constructorWriter.visitMethod( Opcodes.ACC_PUBLIC, "<init>", descriptor, null, null );
			method.visitCode();
			method.visitVarInsn( Opcodes.ALOAD, 0 );
			method.visitMethodInsn( Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false );
			method.visitInsn( Opcodes.RETURN );
			method.visitMaxs( 0, 0 );
			method.visitEnd();
			List<AotParameterMetadata> parameters = new ArrayList<>();
			for ( int argument = 0; argument < arity; argument++ )
				parameters.add( new AotParameterMetadata( "arg", "D", true ) );
			overloads.add( new AotConstructorMetadata( constructorHost, constructorHost, descriptor, parameters ) );
		}
		generator.emitHostMethods( constructorWriter, constructorType, Set.of(), Set.of(), overloads );
		constructorWriter.visitEnd();
		write( hosts, constructorHost, constructorWriter.toByteArray() );
		types.add( constructorType );
		for ( var entry : generator.generateClasses( types, false ).entrySet() ) {
			// Non-public hosts need their bridges in the same defining classloader.
			write( entry.getKey().endsWith( "$$HibernateAccessorBridge" ) ? hosts : application, entry.getKey(), entry.getValue() );
		}
		for ( Class<?> support : List.of( RuntimeProbe.class, RuntimeProbe.Checked.class, PublicBean.class ) ) {
			write( hosts, support.getName(), bytes( support ) );
		}
		String core = Path.of( AccessorFactory.class.getProtectionDomain().getCodeSource().getLocation().toURI() ).toString();
		Path log = temporary.resolve( "runtime.log" );
		Process process = new ProcessBuilder( Path.of( System.getProperty( "java.home" ), "bin", "java" ).toString(),
				"-Xverify:all", "-cp", hosts + File.pathSeparator + core, RuntimeProbe.class.getName(), application.toString() )
				.redirectErrorStream( true ).redirectOutput( log.toFile() ).start();
		try {
			assertThat( process.waitFor( 60, TimeUnit.SECONDS ) ).as( "runtime process completed" ).isTrue();
			assertThat( process.exitValue() ).withFailMessage( Files.readString( log ) ).isZero();
		}
		finally {
			process.destroyForcibly();
		}
	}

	@Test
	void namedFactoryUsesExportedPublicMembersAndDelegatesMisses() throws Exception {
		Path model = temporary.resolve( "model" );
		Path app = temporary.resolve( "app" );
		write( model, PublicBean.class.getName(), bytes( PublicBean.class ) );
		Path descriptor = temporary.resolve( "module-info.java" );
		Files.writeString( descriptor, "module model { exports " + PublicBean.class.getPackageName() + " to app; }" );
		var compiler = ToolProvider.getSystemJavaCompiler();
		assertThat( compiler.run( null, null, null, "--patch-module", "model=" + model, "-d", model.toString(),
				descriptor.toString() ) ).isZero();

		var generator = new AsmAotGenerator( new GenerationNames( "generated.Factory", "generated.Reader",
				"generated.Writer", "generated.Instantiator" ), new AotChunkSizes( 1, 1, 1, 1, 1, 1, 1, 1 ) );
		for ( var entry : generator.generateClasses( publicDispatchers(), true ).entrySet() ) {
			write( app, entry.getKey(), entry.getValue() );
		}
		String modulePath = String.join( File.pathSeparator, model.toString(), location( AccessorFactory.class ),
				location( Class.forName( "org.jboss.logging.Logger" ) ) );
		Files.writeString( descriptor, "module app { requires model; requires org.hibernate.accessor; }" );
		Path main = temporary.resolve( "Main.java" );
		Files.writeString( main, """
				package generated;
				import java.lang.invoke.MethodHandles;
				import java.math.BigDecimal;
				import java.net.URL;
				import java.net.URLClassLoader;
				import org.hibernate.accessor.AccessorFactory;
				import %s;
				public class Main {
					public static void main(String[] args) throws Exception {
						var factory = Factory.create(AccessorFactory.reflection(MethodHandles.lookup()));
						var bean = factory.instantiator(PublicBean.class.getConstructor()).create();
						var field = PublicBean.class.getField("value");
						var reader = factory.valueReader(field);
						if (reader.getClass() != Reader.class) throw new AssertionError("unexpected fallback");
						factory.valueWriter(field).set(bean, 9);
						if (!Long.valueOf(9).equals(reader.get(bean))) throw new AssertionError("field dispatch");
						var methodWriter = factory.valueWriter(PublicBean.class.getMethod("set", long.class));
						var methodReader = factory.valueReader(PublicBean.class.getMethod("get"));
						if (methodWriter.getClass() != Writer.class || methodReader.getClass() != Reader.class)
							throw new AssertionError("unexpected method fallback");
						methodWriter.set(bean, 12);
						if (!Long.valueOf(12).equals(methodReader.get(bean))) throw new AssertionError("method dispatch");
						var copy = factory.instantiator(String.class.getConstructor(char[].class));
						if (!copy.getClass().equals(Instantiator.class) || !copy.create("jdk".toCharArray()).equals("jdk"))
							throw new AssertionError("constructor dispatch");
						// Unregistered members on registered and unregistered types must honor the fallback.
						var missing = factory.instantiator(String.class.getConstructor());
						if (missing.getClass().equals(Instantiator.class) || !missing.create().isEmpty())
							throw new AssertionError("constructor fallback");
						var missingField = factory.valueReader(PublicBean.class.getField("constant"));
						if (missingField.getClass().equals(Reader.class) || !Long.valueOf(1).equals(missingField.get(bean)))
							throw new AssertionError("field fallback");
						var missingType = factory.instantiator(BigDecimal.class.getConstructor(long.class));
						if (missingType.getClass().equals(Instantiator.class) || !BigDecimal.valueOf(5).equals(missingType.create(5L)))
							throw new AssertionError("unregistered type fallback");
						// Same-name class from another loader must not dispatch to the registered dispatcher.
						try (var foreign = new URLClassLoader(new URL[] { PublicBean.class.getProtectionDomain().getCodeSource().getLocation() }, null)) {
							Class<?> other = foreign.loadClass(PublicBean.class.getName());
							Object foreignBean = factory.instantiator(other.getConstructor()).create();
							var foreignField = other.getField("value");
							var foreignWriter = factory.valueWriter(foreignField);
							var foreignReader = factory.valueReader(foreignField);
							if (foreignWriter.getClass().equals(Writer.class) || foreignReader.getClass().equals(Reader.class))
								throw new AssertionError("foreign loader used generated accessor");
							foreignWriter.set(foreignBean, 33L);
							if (!Long.valueOf(33).equals(foreignReader.get(foreignBean)))
								throw new AssertionError("foreign fallback dispatch");
						}
					}
				}
				""".formatted( PublicBean.class.getName() ) );
		assertThat( compiler.run( null, null, null, "--module-path", modulePath, "--patch-module", "app=" + app,
				"-d", app.toString(), descriptor.toString(), main.toString() ) ).isZero();
		Path log = temporary.resolve( "module.log" );
		Process process = new ProcessBuilder( Path.of( System.getProperty( "java.home" ), "bin", "java" ).toString(),
				"-Xverify:all", "--module-path", modulePath + File.pathSeparator + app, "-m", "app/generated.Main" )
				.redirectErrorStream( true ).redirectOutput( log.toFile() ).start();
		try {
			assertThat( process.waitFor( 60, TimeUnit.SECONDS ) ).isTrue();
			assertThat( process.exitValue() ).withFailMessage( Files.readString( log ) ).isZero();
		}
		finally {
			process.destroyForcibly();
		}
	}

	@Test
	void publicTargetDispatchDistinguishesSameNameFields() throws Exception {
		String name = "fixtures.SameNameFields";
		ClassWriter writer = new ClassWriter( ClassWriter.COMPUTE_MAXS );
		writer.visit( GENERATED_CLASS_VERSION, Opcodes.ACC_PUBLIC, "fixtures/SameNameFields", null, "java/lang/Object", null );
		writer.visitField( Opcodes.ACC_PUBLIC, "value", "I", null, null ).visitEnd();
		writer.visitField( Opcodes.ACC_PUBLIC, "value", "Ljava/lang/String;", null, null ).visitEnd();
		var ctor = writer.visitMethod( Opcodes.ACC_PUBLIC, "<init>", "()V", null, null );
		ctor.visitCode();
		ctor.visitVarInsn( Opcodes.ALOAD, 0 );
		ctor.visitMethodInsn( Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false );
		ctor.visitInsn( Opcodes.RETURN );
		ctor.visitMaxs( 0, 0 );
		ctor.visitEnd();
		writer.visitEnd();
		// Generate the dispatcher before the target exists on the runtime classpath.
		var registered = new AotFieldMetadata( "value", "I", true, name );
		var target = new AotPublicDispatcherRegistration( name, false, Set.of( registered ), Set.of( registered ), Set.of() );
		var names = new GenerationNames( "generated.Factory", "generated.Reader", "generated.Writer", "generated.Instantiator" );
		var generator = new AsmAotGenerator( names );
		for ( var entry : generator.generateClasses( List.of( target ), true ).entrySet() ) {
			write( temporary, entry.getKey(), entry.getValue() );
		}
		write( temporary, name, writer.toByteArray() );
		try ( var loader = new URLClassLoader( new URL[] { temporary.toUri().toURL() }, getClass().getClassLoader() ) ) {
			Class<?> bean = loader.loadClass( name );
			var factory = (AccessorFactory) loader.loadClass( names.factory() ).getMethod( "create", AccessorFactory.class )
					.invoke( null, AccessorFactory.reflection( MethodHandles.lookup() ) );
			Object instance = bean.getConstructor().newInstance();
			for ( var field : bean.getDeclaredFields() ) {
				var reader = factory.valueReader( field );
				var fieldWriter = factory.valueWriter( field );
				boolean generated = field.getType() == int.class;
				assertThat( reader.getClass().getName().equals( names.reader() ) ).isEqualTo( generated );
				assertThat( fieldWriter.getClass().getName().equals( names.writer() ) ).isEqualTo( generated );
				Object value = generated ? 42 : "fallback";
				fieldWriter.set( instance, value );
				assertThat( reader.get( instance ) ).isEqualTo( value );
				assertThat( field.get( instance ) ).isEqualTo( value );
			}
		}
	}

	@Test
	void rejectsInterfaceFieldReadersAndWriters() {
		String name = "java.sql.ResultSet";
		var field = new AotFieldMetadata( "FETCH_FORWARD", "I", true, name );
		assertThatThrownBy( () -> new AotPublicDispatcherRegistration( name, true, Set.of( field ), Set.of(), Set.of() ) )
				.isInstanceOf( IllegalArgumentException.class );
		assertThatThrownBy( () -> new AotPublicDispatcherRegistration( name, true, Set.of(), Set.of( field ), Set.of() ) )
				.isInstanceOf( IllegalArgumentException.class );
	}

	@Test
	void rejectsInvalidPublicRegistrations() {
		String name = PublicBean.class.getName();
		var wrongInterfaceFlag = new AotMethodMetadata( "getValue", "()I", true, name, false, "I" );
		assertThatThrownBy( () -> new AotPublicDispatcherRegistration( name, true, Set.of( wrongInterfaceFlag ), Set.of(), Set.of() ) )
				.isInstanceOf( IllegalArgumentException.class );
		var wrongCtor = new AotConstructorMetadata( name, name, "(I)V", List.of() );
		assertThatThrownBy( () -> new AotPublicDispatcherRegistration( name, false, Set.of(), Set.of(), Set.of( wrongCtor ) ) )
				.isInstanceOf( IllegalArgumentException.class );
		// Arity, void reader, primitive flag, and declaring-class mismatches.
		var voidReader = new AotMethodMetadata( "set", "(J)V", true, name, false, "V" );
		assertThatThrownBy( () -> new AotPublicDispatcherRegistration( name, false, Set.of( voidReader ), Set.of(), Set.of() ) )
				.isInstanceOf( IllegalArgumentException.class );
		var wrongPrimitive = new AotFieldMetadata( "value", "J", false, name );
		assertThatThrownBy( () -> new AotPublicDispatcherRegistration( name, false, Set.of( wrongPrimitive ), Set.of(), Set.of() ) )
				.isInstanceOf( IllegalArgumentException.class );
		var wrongDeclaring = new AotFieldMetadata( "value", "J", true, AotBean.class.getName() );
		assertThatThrownBy( () -> new AotPublicDispatcherRegistration( name, false, Set.of( wrongDeclaring ), Set.of(), Set.of() ) )
				.isInstanceOf( IllegalArgumentException.class );
		// Each declaring class can appear only once in the registration list.
		var generator = new AsmAotGenerator( new GenerationNames( "generated.Factory", "generated.Reader",
				"generated.Writer", "generated.Instantiator" ) );
		var publicTarget = new AotPublicDispatcherRegistration( name, false, Set.of(), Set.of(), Set.of() );
		var hostMeta = new AotTypeMetadata( PublicBean.class.getPackageName(), name, name, true, false );
		assertThatThrownBy( () -> generator.generateClasses( List.of( hostMeta, publicTarget ), false ) )
				.isInstanceOf( IllegalArgumentException.class ).hasMessageContaining( "Duplicate" );
		assertThatThrownBy( () -> generator.generateClasses( List.of( publicTarget, publicTarget ), false ) )
				.isInstanceOf( IllegalArgumentException.class ).hasMessageContaining( "Duplicate" );
		// Public target colliding with any configured output name or a host-side bridge is rejected.
		for ( GenerationNames collidingNames : List.of(
				new GenerationNames( name, "generated.Reader", "generated.Writer", "generated.Instantiator" ),
				new GenerationNames( "generated.Factory", name, "generated.Writer", "generated.Instantiator" ),
				new GenerationNames( "generated.Factory", "generated.Reader", name, "generated.Instantiator" ),
				new GenerationNames( "generated.Factory", "generated.Reader", "generated.Writer", name ) ) ) {
			var collidingGenerator = new AsmAotGenerator( collidingNames );
			assertThatThrownBy( () -> collidingGenerator.generateClasses( List.of( publicTarget ), false ) )
					.isInstanceOf( IllegalArgumentException.class ).hasMessageContaining( "collides" );
		}
		// Use a public target whose binary name equals a non-public host's bridge name.
		var bridgeNamedTarget = new AotPublicDispatcherRegistration( Fake$$HibernateAccessorBridge.class.getName(), false, Set.of(), Set.of(), Set.of() );
		var nestedHostName = Fake$$HibernateAccessorBridge.class.getName().replace( "$$HibernateAccessorBridge", "" );
		var nestedNonPublicHost = new AotTypeMetadata( PublicBean.class.getPackageName(), nestedHostName, nestedHostName, false, false );
		assertThatThrownBy( () -> generator.generateClasses( List.of( nestedNonPublicHost, bridgeNamedTarget ), false ) )
				.isInstanceOf( IllegalArgumentException.class ).hasMessageContaining( "collides" );
	}

	public static class Fake$$HibernateAccessorBridge {
	}

	private static String location(Class<?> type) throws Exception {
		return Path.of( type.getProtectionDomain().getCodeSource().getLocation().toURI() ).toString();
	}

	private static List<AotPublicDispatcherRegistration> publicDispatchers() {
		String name = PublicBean.class.getName();
		var field = new AotFieldMetadata( "value", "J", true, name );
		var get = new AotMethodMetadata( "get", "()J", true, name, false, "J" );
		var set = new AotMethodMetadata( "set", "(J)V", true, name, false, "V" );
		var ctor = new AotConstructorMetadata( name, name, "()V", List.of() );
		String sequence = "java.lang.CharSequence";
		var length = new AotMethodMetadata( "length", "()I", true, sequence, true, "I" );
		return List.of( new AotPublicDispatcherRegistration( sequence, true, Set.of( length ), Set.of(), Set.of() ),
				new AotPublicDispatcherRegistration( name, false, Set.of( get, field ), Set.of( set, field ), Set.of( ctor ) ),
				PrepareTck.constructorTarget( "java.lang.String", "[C", false ) );
	}

	private static byte[] bytes(Class<?> type) throws Exception {
		try ( var stream = type.getResourceAsStream( "/" + type.getName().replace( '.', '/' ) + ".class" ) ) {
			return stream.readAllBytes();
		}
	}

	private static void write(Path root, String name, byte[] bytes) throws Exception {
		Path file = root.resolve( name.replace( '.', '/' ) + ".class" );
		Files.createDirectories( file.getParent() );
		Files.write( file, bytes );
	}
}
