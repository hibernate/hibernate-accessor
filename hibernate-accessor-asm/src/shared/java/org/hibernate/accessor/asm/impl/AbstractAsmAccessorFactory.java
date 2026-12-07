package org.hibernate.accessor.asm.impl;

import java.lang.invoke.MethodHandles;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.hibernate.accessor.AccessorException;
import org.hibernate.accessor.AccessorFactory;
import org.hibernate.accessor.Instantiator;
import org.hibernate.accessor.MultiValueAccessorGenerationException;
import org.hibernate.accessor.MultiValueReader;
import org.hibernate.accessor.MultiValueWriter;
import org.hibernate.accessor.ValueReader;
import org.hibernate.accessor.ValueWriter;
import org.hibernate.accessor.asm.spi.AsmBulkAccessor;
import org.hibernate.accessor.spi.AccessContext;
import org.hibernate.accessor.spi.AccessorConfiguration;
import org.hibernate.accessor.spi.BulkAccessorMetadata;
import org.hibernate.accessor.spi.BytecodeDumper;
import org.hibernate.accessor.spi.CrossClassLoaderLookupBridge;
import org.hibernate.accessor.spi.MemberValidation;

import org.jboss.logging.Logger;

import org.objectweb.asm.Type;

/**
 * Abstract base class for ASM-based accessor factories.
 * Provides shared logic for multi-value accessors and common infrastructure.
 */
public abstract class AbstractAsmAccessorFactory implements org.hibernate.accessor.asm.AsmAccessorFactory {

	private static final Logger LOG = Logger.getLogger( AbstractAsmAccessorFactory.class );

	// we only need it to create hidden classes for generated multi readers/writers
	private static final MethodHandles.Lookup ACCESSOR_MODULE_LOOKUP = MethodHandles.lookup();

	protected final MethodHandles.Lookup callerLookup;
	protected final CrossClassLoaderLookupBridge lookupBridge;
	protected final BytecodeDumper bytecodeDumper;
	protected final AccessorFactory fallback;
	private final AccessContext access;
	private final ClassValue<AtomicReference<WeakReference<AsmBulkAccessor>>> cache;

	protected AbstractAsmAccessorFactory(AccessorConfiguration configuration) {
		this.callerLookup = configuration.lookup();
		this.fallback = AccessorFactory.methodHandle( configuration );
		this.access = configuration.accessContext();
		this.lookupBridge = new CrossClassLoaderLookupBridge( access, AsmBridgeClassGenerator::generate,
				AccessorFactory.class.getModule(), AbstractAsmAccessorFactory.class.getModule() );
		this.bytecodeDumper = new BytecodeDumper( configuration );
		this.cache = new ClassValue<>() {
			@Override
			protected AtomicReference<WeakReference<AsmBulkAccessor>> computeValue(Class<?> type) {
				return new AtomicReference<>();
			}
		};
	}

	@Override
	public abstract <T> Instantiator<T> instantiator(Constructor<T> constructor);

	@Override
	public ValueReader<?> valueReader(Field field) {
		MemberValidation.validateInstanceMember( field );
		try {
			return doValueReader( field );
		}
		catch (RuntimeException | LinkageError e) {
			LOG.debugf( e, "Failed to create ASM value reader for %s, using fallback", field );
			return fallback.valueReader( field );
		}
	}

	protected abstract ValueReader<?> doValueReader(Field field);

	@Override
	public ValueReader<?> valueReader(Method method) {
		MemberValidation.validateReaderMethod( method );
		try {
			return doValueReader( method );
		}
		catch (RuntimeException | LinkageError e) {
			LOG.debugf( e, "Failed to create ASM value reader for %s, using fallback", method );
			return fallback.valueReader( method );
		}
	}

	protected abstract ValueReader<?> doValueReader(Method method);

	@Override
	public ValueWriter valueWriter(Field field) {
		MemberValidation.validateInstanceMember( field );
		if ( Modifier.isFinal( field.getModifiers() ) ) {
			return fallback.valueWriter( field );
		}
		try {
			return doValueWriter( field );
		}
		catch (RuntimeException | LinkageError e) {
			LOG.debugf( e, "Failed to create ASM value writer for %s, using fallback", field );
			return fallback.valueWriter( field );
		}
	}

	protected abstract ValueWriter doValueWriter(Field field);

	@Override
	public ValueWriter valueWriter(Method setter) {
		MemberValidation.validateWriterMethod( setter );
		try {
			return doValueWriter( setter );
		}
		catch (RuntimeException | LinkageError e) {
			LOG.debugf( e, "Failed to create ASM value writer for %s, using fallback", setter );
			return fallback.valueWriter( setter );
		}
	}

	protected abstract ValueWriter doValueWriter(Method setter);

	@Override
	public MultiValueReader multiValueReader(Class<?> declaringClass, Member... members) {
		if ( members.length == 0 ) {
			throw new IllegalArgumentException( "At least one member is required" );
		}
		for ( Member member : members ) {
			MemberValidation.validateMemberDeclaringType( declaringClass, member );
			MemberValidation.validateReaderMember( member );
		}
		try {
			if ( allSameDeclaringClass( declaringClass, members ) ) {
				return generateDirectReader( members );
			}
			return generateBulkBasedReader( members );
		}
		catch (RuntimeException | LinkageError e) {
			LOG.debugf( e, "Failed to create ASM multi-value reader for %s, using fallback", declaringClass );
			return fallback.multiValueReader( declaringClass, members );
		}
	}

	@Override
	public MultiValueWriter multiValueWriter(Class<?> declaringClass, Member... members) {
		if ( members.length == 0 ) {
			throw new IllegalArgumentException( "At least one member is required" );
		}
		for ( Member member : members ) {
			MemberValidation.validateMemberDeclaringType( declaringClass, member );
			MemberValidation.validateWriterMember( member );
		}
		// Nestmate access does not permit PUTFIELD on another class's final field.
		// Reject before the generation/fallback block so the caller can use per-property access.
		for ( Member member : members ) {
			if ( member instanceof Field field && Modifier.isFinal( field.getModifiers() ) ) {
				throw new MultiValueAccessorGenerationException( "Cannot generate a multi-value writer for final field " + field );
			}
		}
		try {
			if ( allSameDeclaringClass( declaringClass, members ) ) {
				return generateDirectWriter( members );
			}
			return generateBulkBasedWriter( members );
		}
		catch (RuntimeException | LinkageError e) {
			LOG.debugf( e, "Failed to create ASM multi-value writer for %s, using fallback", declaringClass );
			return fallback.multiValueWriter( declaringClass, members );
		}
	}

	protected void requireNestmateAccess(Class<?> target, Class<?>... dependencies) {
		try {
			ClassLoader loader = target.getClassLoader();
			for ( Class<?> dependency : dependencies ) {
				if ( Class.forName( dependency.getName(), false, loader ) != dependency ) {
					throw new AccessorException( "Incompatible " + dependency.getName() + " in loader of " + target.getName() );
				}
			}
			access.privateLookup( target );
		}
		catch (ClassNotFoundException | IllegalAccessException e) {
			throw new AccessorException( "Cannot define accessor for " + target.getName(), e );
		}
	}

	protected void requireWriterAccess(Class<?> target, Class<?> spi, Member... members) {
		for ( Member member : members ) {
			Class<?> type = member instanceof Field field ? field.getType() : ( (Method) member ).getParameterTypes()[0];
			// The generated widening check throws AccessorException on an incompatible value.
			if ( BytecodeSupport.emitsWideningConversion( type ) ) {
				requireNestmateAccess( target, spi, AccessorException.class );
				return;
			}
		}
		requireNestmateAccess( target, spi );
	}

	protected MultiValueReader generateDirectReader(Member[] members) {
		final Class<?> targetClass = members[0].getDeclaringClass();
		requireNestmateAccess( targetClass, MultiValueReader.class );
		final byte[] bytecode = AsmMultiValueClassGenerator.generateReader( targetClass, members );
		bytecodeDumper.dump( Type.getInternalName( targetClass ) + "$$HibernateAccessorMultiReader_" + java.util.UUID.randomUUID(), bytecode );
		try {
			return (MultiValueReader) lookupBridge.defineAccessor( callerLookup, targetClass, bytecode );
		}
		catch (Exception e) {
			throw new MultiValueAccessorGenerationException(
					"Failed to create direct multi-value reader for " + targetClass.getName(), e );
		}
	}

	protected MultiValueWriter generateDirectWriter(Member[] members) {
		final Class<?> targetClass = members[0].getDeclaringClass();
		requireWriterAccess( targetClass, MultiValueWriter.class, members );
		final byte[] bytecode = AsmMultiValueClassGenerator.generateWriter( targetClass, members );
		bytecodeDumper.dump( Type.getInternalName( targetClass ) + "$$HibernateAccessorMultiWriter_" + java.util.UUID.randomUUID(), bytecode );
		try {
			return (MultiValueWriter) lookupBridge.defineAccessor( callerLookup, targetClass, bytecode );
		}
		catch (Exception e) {
			throw new MultiValueAccessorGenerationException(
					"Failed to create direct multi-value writer for " + targetClass.getName(), e );
		}
	}

	protected MultiValueReader generateBulkBasedReader(Member[] members) {
		final BulkAccessorLayout layout = buildBulkAccessorLayout( members );
		final byte[] bytecode = AsmMultiValueClassGenerator.generateBulkReader(
				layout.accesses,
				layout.accessors.length
		);
		bytecodeDumper.dump( Type.getInternalName( members[0].getDeclaringClass() ) + "$$HibernateAccessorMultiBulkReader_" + java.util.UUID.randomUUID(), bytecode );
		try {
			final MethodHandles.Lookup hiddenLookup = ACCESSOR_MODULE_LOOKUP.defineHiddenClass( bytecode, true );
			final Class<?>[] paramTypes = new Class<?>[layout.accessors.length];
			Arrays.fill( paramTypes, AsmBulkAccessor.class );
			return (MultiValueReader) hiddenLookup.lookupClass()
					.getDeclaredConstructor( paramTypes )
					.newInstance( (Object[]) layout.accessors );
		}
		catch (Exception e) {
			throw new MultiValueAccessorGenerationException( "Failed to create bulk-based multi-value reader", e );
		}
	}

	protected MultiValueWriter generateBulkBasedWriter(Member[] members) {
		final BulkAccessorLayout layout = buildBulkAccessorLayout( members );
		final byte[] bytecode = AsmMultiValueClassGenerator.generateBulkWriter(
				layout.accesses,
				layout.accessors.length
		);
		bytecodeDumper.dump( "org/hibernate/accessor/asm/impl/HibernateAccessorMultiBulkWriter", bytecode );
		try {
			final MethodHandles.Lookup hiddenLookup = ACCESSOR_MODULE_LOOKUP.defineHiddenClass( bytecode, true );
			final Class<?>[] paramTypes = new Class<?>[layout.accessors.length];
			Arrays.fill( paramTypes, AsmBulkAccessor.class );
			return (MultiValueWriter) hiddenLookup.lookupClass()
					.getDeclaredConstructor( paramTypes )
					.newInstance( (Object[]) layout.accessors );
		}
		catch (Exception e) {
			throw new MultiValueAccessorGenerationException( "Failed to create bulk-based multi-value writer", e );
		}
	}

	/**
	 * Gets or creates the bulk accessor for a given class.
	 * Uses weak references to avoid retaining the library classloader when the factory is discarded.
	 * Used by multi-value accessor generation and by the BULK_SWITCH strategy.
	 */
	protected final AsmBulkAccessor getOrCreateBulkAccessor(Class<?> declaringClass) {
		// A ClassValue entry can outlive its ClassValue until the key's map is cleaned.
		// Do not attach a library-defined value strongly to a longer-lived entity class:
		// it would retain the library's loader even after the factory is discarded.
		var slot = cache.get( declaringClass );
		var current = slot.get();
		AsmBulkAccessor cached = current == null ? null : current.get();
		if ( cached != null ) {
			return cached;
		}
		synchronized (slot) {
			var reference = slot.get();
			AsmBulkAccessor accessor = reference == null ? null : reference.get();
			if ( accessor == null ) {
				requireNestmateAccess( declaringClass, AsmBulkAccessor.class, BulkAccessorMetadata.class, AccessorException.class );
				accessor = AsmBulkAccessorBuilder.create( declaringClass, lookupBridge, callerLookup, bytecodeDumper );
				slot.set( new WeakReference<>( accessor ) );
			}
			return accessor;
		}
	}

	private BulkAccessorLayout buildBulkAccessorLayout(Member[] members) {
		final Map<Class<?>, Integer> classToFieldIndex = new LinkedHashMap<>();
		for ( Member member : members ) {
			classToFieldIndex.computeIfAbsent( member.getDeclaringClass(), cls -> classToFieldIndex.size() );
		}

		// Preflight every declaring class up front so an ineligible superclass does not leave
		// a partially emitted bulk accessor for an earlier eligible declaring class.
		for ( Class<?> declaringClass : classToFieldIndex.keySet() ) {
			requireNestmateAccess( declaringClass, AsmBulkAccessor.class, BulkAccessorMetadata.class, AccessorException.class );
		}

		final AsmBulkAccessor[] accessors = new AsmBulkAccessor[classToFieldIndex.size()];
		for ( var entry : classToFieldIndex.entrySet() ) {
			final AsmBulkAccessor accessor = getOrCreateBulkAccessor( entry.getKey() );
			accessors[entry.getValue()] = accessor;
		}

		final BulkMemberAccess[] accesses = new BulkMemberAccess[members.length];
		for ( int i = 0; i < members.length; i++ ) {
			final int fieldIdx = classToFieldIndex.get( members[i].getDeclaringClass() );
			final AsmBulkAccessor accessor = accessors[fieldIdx];
			final boolean isField = members[i] instanceof Field;
			final int memberIdx = isField ? accessor.fieldIndex( (Field) members[i] ) : accessor.methodIndex( (Method) members[i] );
			accesses[i] = new BulkMemberAccess( fieldIdx, memberIdx, isField );
		}

		return new BulkAccessorLayout( accesses, accessors );
	}

	protected record BulkAccessorLayout(BulkMemberAccess[] accesses,
										AsmBulkAccessor[] accessors) {
	}

	private static boolean allSameDeclaringClass(Class<?> declaringClass, Member[] members) {
		if ( members.length == 0 ) {
			return true;
		}
		for ( int i = 0; i < members.length; i++ ) {
			if ( members[i].getDeclaringClass() != declaringClass ) {
				return false;
			}
		}
		return true;
	}

	protected Logger getLogger() {
		return LOG;
	}
}
