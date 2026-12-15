package org.hibernate.accessor.tck.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.hibernate.accessor.AccessorFactory;
import org.hibernate.accessor.MultiValueReader;
import org.hibernate.accessor.ValueReader;
import org.hibernate.accessor.spi.AccessorConfiguration;
import org.hibernate.accessor.tck.tests.beans.LifecycleBean;
import org.hibernate.accessor.tck.tests.beans.PrimitiveFieldBean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public abstract class AbstractPreflightTest {
	private static final String STRATEGY_PROPERTY = "hibernate.accessor.generation.strategy";

	@TempDir
	Path dump;

	protected abstract AccessorFactory factory(AccessorConfiguration configuration);

	private AccessorFactory factory() {
		return factory( new AccessorConfiguration( MethodHandles.lookup(), Map.of(
				STRATEGY_PROPERTY, System.getProperty( STRATEGY_PROPERTY, "BULK_SWITCH" ),
				AccessorConfiguration.DUMP_BYTECODE_DIR, dump.toString() ) ) );
	}

	@Test
	void openedBootstrapType() throws Exception {
		var factory = factory();
		var type = AtomicInteger.class;
		MethodHandles.privateLookupIn( type, MethodHandles.lookup() );
		var instantiator = factory.instantiator( type.getConstructor( int.class ) );
		assertFallback( instantiator, ".methodhandle." );
		var number = instantiator.create( 1 );

		var get = type.getMethod( "get" );
		var set = type.getMethod( "set", int.class );
		var methodWriter = factory.valueWriter( set );
		var methodReader = factory.valueReader( get );
		assertFallback( methodWriter, ".methodhandle." );
		assertFallback( methodReader, ".methodhandle." );
		methodWriter.set( number, 2 );
		assertEquals( 2, methodReader.get( number ) );

		var field = type.getDeclaredField( "value" );
		var fieldWriter = factory.valueWriter( field );
		var fieldReader = factory.valueReader( field );
		assertFallback( fieldWriter, ".methodhandle." );
		assertFallback( fieldReader, ".methodhandle." );
		fieldWriter.set( number, (short) 4 );
		assertEquals( 4, fieldReader.get( number ) );

		var multiWriter = factory.multiValueWriter( type, field, set );
		var multiReader = factory.multiValueReader( type, field, get );
		assertFallback( multiWriter, ".methodhandle." );
		assertFallback( multiReader, ".methodhandle." );
		multiWriter.set( number, new Object[] { 3, 5 } );
		assertArrayEquals( new Object[] { 5, 5 }, multiReader.get( number ) );

		// Closed JDK package falls through method-handle fallback to reflection without emitting bytecode.
		var stringInstantiator = factory.instantiator( String.class.getConstructor( String.class ) );
		assertFallback( stringInstantiator, ".reflection." );
		String copy = stringInstantiator.create( "jdk" );
		assertEquals( "jdk", copy );
		assertNotSame( "jdk", copy );

		assertFalse( hasDumpedClass() );
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void isolatedEntity(boolean duplicateSpi) throws Exception {
		var factory = factory();
		URL beans = location( LifecycleBean.class );
		URL[] classpath = duplicateSpi
				? new URL[] { beans, location( AccessorFactory.class ), location( factory.getClass() ) }
				: new URL[] { beans };
		try ( var loader = new URLClassLoader( classpath, ClassLoader.getPlatformClassLoader() ) ) {
			if ( duplicateSpi ) {
				assertNotSame( ValueReader.class, loader.loadClass( ValueReader.class.getName() ) );
			}
			else {
				assertThrows( ClassNotFoundException.class, () -> loader.loadClass( ValueReader.class.getName() ) );
			}
			Class<?> type = loader.loadClass( LifecycleBean.class.getName() );
			var instantiator = factory.instantiator( type.getConstructor() );
			assertFallback( instantiator, ".methodhandle." );
			var bean = instantiator.create();

			var field = type.getField( "value" );
			var fieldWriter = factory.valueWriter( field );
			var fieldReader = factory.valueReader( field );
			assertFallback( fieldWriter, ".methodhandle." );
			assertFallback( fieldReader, ".methodhandle." );
			fieldWriter.set( bean, "single" );
			assertEquals( "single", fieldReader.get( bean ) );

			var getter = type.getMethod( "getValue" );
			var setter = type.getMethod( "setValue", String.class );
			var methodWriter = factory.valueWriter( setter );
			var methodReader = factory.valueReader( getter );
			assertFallback( methodWriter, ".methodhandle." );
			assertFallback( methodReader, ".methodhandle." );
			methodWriter.set( bean, "method" );
			assertEquals( "method", methodReader.get( bean ) );

			var multiWriter = factory.multiValueWriter( type, field );
			var multiReader = factory.multiValueReader( type, field );
			assertFallback( multiWriter, ".methodhandle." );
			assertFallback( multiReader, ".methodhandle." );
			multiWriter.set( bean, new Object[] { "multi" } );
			assertArrayEquals( new Object[] { "multi" }, multiReader.get( bean ) );

			// Exercise primitive widening through the fallback.
			Class<?> primitiveType = loader.loadClass( PrimitiveFieldBean.class.getName() );
			var primitiveBean = factory.instantiator( primitiveType.getConstructor() ).create();
			var longField = primitiveType.getDeclaredField( "longField" );
			var longSetter = primitiveType.getMethod( "setLongField", long.class );
			var longGetter = primitiveType.getMethod( "getLongField" );
			var longFieldWriter = factory.valueWriter( longField );
			assertFallback( longFieldWriter, ".methodhandle." );
			longFieldWriter.set( primitiveBean, 7 );
			assertEquals( 7L, factory.valueReader( longField ).get( primitiveBean ) );
			var longMethodWriter = factory.valueWriter( longSetter );
			assertFallback( longMethodWriter, ".methodhandle." );
			longMethodWriter.set( primitiveBean, (short) 9 );
			assertEquals( 9L, factory.valueReader( longGetter ).get( primitiveBean ) );
			var longMultiWriter = factory.multiValueWriter( primitiveType, longField );
			assertFallback( longMultiWriter, ".methodhandle." );
			longMultiWriter.set( primitiveBean, new Object[] { 11 } );
			assertArrayEquals( new Object[] { 11L }, factory.multiValueReader( primitiveType, longField ).get( primitiveBean ) );
		}
		assertFalse( hasDumpedClass() );
		factory.valueReader( LifecycleBean.class.getField( "value" ) );
		assertTrue( hasDumpedClass() );
	}

	@Test
	void missingOrInaccessibleDependencyAllowsFallback() throws Exception {
		for ( LinkageError failure : new LinkageError[] { new NoClassDefFoundError(), new IllegalAccessError() } ) {
			Class<?> type = beanWithDependencyFailure( failure );
			var field = type.getField( "value" );
			var bean = type.getConstructor().newInstance();
			field.set( bean, "test" );
			assertArrayEquals( new Object[] { "test" }, factory().multiValueReader( type, field ).get( bean ) );
		}
		assertFalse( hasDumpedClass() );
	}

	@Test
	void malformedBytecodeIsNotHiddenByFallback() throws Exception {
		for ( LinkageError failure : new LinkageError[] { new VerifyError(), new ClassFormatError() } ) {
			Class<?> type = beanWithDependencyFailure( failure );
			var field = type.getField( "value" );
			assertSame( failure, assertThrows( LinkageError.class, () -> factory().multiValueReader( type, field ) ) );
		}
	}

	private static Class<?> beanWithDependencyFailure(LinkageError failure) throws ClassNotFoundException {
		String bean = LifecycleBean.class.getName();
		return new IsolatingClassLoader( Set.of( bean ), LifecycleBean.class.getClassLoader() ) {
			@Override
			protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
				if ( name.equals( MultiValueReader.class.getName() ) ) {
					throw failure;
				}
				return super.loadClass( name, resolve );
			}
		}.loadClass( bean );
	}

	@Test
	void mixedHierarchyMultiValueSkipsEmissionWhenSuperclassFailsPreflight() throws Exception {
		var factory = factory();
		var labelField = SubAtomic.class.getField( "label" );
		var superGet = AtomicInteger.class.getMethod( "get" );
		var superSet = AtomicInteger.class.getMethod( "set", int.class );

		var multiWriter = factory.multiValueWriter( SubAtomic.class, labelField, superSet );
		var multiReader = factory.multiValueReader( SubAtomic.class, labelField, superGet );
		assertFallback( multiWriter, ".methodhandle." );
		assertFallback( multiReader, ".methodhandle." );

		var instance = new SubAtomic( 1 );
		multiWriter.set( instance, new Object[] { "updated", 42 } );
		assertArrayEquals( new Object[] { "updated", 42 }, multiReader.get( instance ) );
		assertFalse( hasDumpedClass() );
	}

	@Test
	void invocationFailureIsNotRetried() throws Exception {
		var factory = factory();
		CountingThrowingBean.ctorCalls.set( 0 );
		CountingThrowingBean.getterCalls.set( 0 );
		CountingThrowingBean.setterCalls.set( 0 );

		var instantiator = factory.instantiator( CountingThrowingBean.class.getConstructor( boolean.class ) );
		assertThrows( IllegalStateException.class, () -> instantiator.create( true ) );
		assertEquals( 1, CountingThrowingBean.ctorCalls.get() );

		var instance = new CountingThrowingBean( false );
		var reader = factory.valueReader( CountingThrowingBean.class.getMethod( "getValue" ) );
		var writer = factory.valueWriter( CountingThrowingBean.class.getMethod( "setValue", String.class ) );
		assertThrows( IllegalStateException.class, () -> reader.get( instance ) );
		assertEquals( 1, CountingThrowingBean.getterCalls.get() );
		assertThrows( IllegalStateException.class, () -> writer.set( instance, "x" ) );
		assertEquals( 1, CountingThrowingBean.setterCalls.get() );
	}

	private static void assertFallback(Object accessor, String expectedPackageFragment) {
		assertTrue( accessor.getClass().getName().contains( expectedPackageFragment ),
				() -> "Expected " + expectedPackageFragment + " fallback, got " + accessor.getClass().getName() );
	}

	private static URL location(Class<?> type) {
		return type.getProtectionDomain().getCodeSource().getLocation();
	}

	private boolean hasDumpedClass() throws IOException {
		try ( var files = Files.walk( dump ) ) {
			return files.anyMatch( Files::isRegularFile );
		}
	}

	public static class SubAtomic extends AtomicInteger {
		public String label = "initial";

		public SubAtomic(int initialValue) {
			super( initialValue );
		}
	}

	public static class CountingThrowingBean {
		static final AtomicInteger ctorCalls = new AtomicInteger();
		static final AtomicInteger getterCalls = new AtomicInteger();
		static final AtomicInteger setterCalls = new AtomicInteger();

		public CountingThrowingBean(boolean fail) {
			if ( fail ) {
				ctorCalls.incrementAndGet();
				throw new IllegalStateException( "ctor failure" );
			}
		}

		public String getValue() {
			getterCalls.incrementAndGet();
			throw new IllegalStateException( "getter failure" );
		}

		public void setValue(String value) {
			setterCalls.incrementAndGet();
			throw new IllegalStateException( "setter failure" );
		}
	}
}
