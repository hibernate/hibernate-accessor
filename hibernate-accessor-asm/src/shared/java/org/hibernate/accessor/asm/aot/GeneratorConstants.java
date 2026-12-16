package org.hibernate.accessor.asm.aot;

import static org.hibernate.accessor.asm.aot.GenerationUtil.fqcnToName;

import org.hibernate.accessor.AccessorFactory;
import org.hibernate.accessor.Instantiator;
import org.hibernate.accessor.MultiValueAccessorGenerationException;
import org.hibernate.accessor.MultiValueReader;
import org.hibernate.accessor.MultiValueWriter;
import org.hibernate.accessor.ValueReader;
import org.hibernate.accessor.ValueWriter;
import org.hibernate.accessor.spi.AotCompatibility;

import org.objectweb.asm.Opcodes;


/** Constants used by ASM accessor generation. */
public final class GeneratorConstants {
	private GeneratorConstants() {
	}

	/**
	 * Newly generated classes target Java 17, independently of the application's compiler target.
	 * Transformed hosts retain their original class version; ASM's visitor API version is separate.
	 */
	public static final int GENERATED_CLASS_VERSION = Opcodes.V17;

	/**
	 * Bump when generated code requires a new or changed core API/SPI contract.
	 * Review the runtime range in {@link AotCompatibility} independently.
	 */
	static final int RUNTIME_API_VERSION = 1;

	/**
	 * Bump for incompatible lookup keys, injected signatures or index semantics.
	 * Zero is reserved for a marker inherited from a different declaring class.
	 * Keep the marker signature stable. Chunk sizing and equivalent bytecode changes
	 * do not affect this protocol.
	 */
	static final int DISPATCH_VERSION = 1;

	// Widen only when this factory understands every dispatch format in the range.
	static final int MIN_DISPATCH_VERSION = DISPATCH_VERSION;
	static final int MAX_DISPATCH_VERSION = DISPATCH_VERSION;

	static final String AOT_COMPATIBILITY_INTERNAL = fqcnToName( AotCompatibility.class.getName() );
	static final String METHOD_NAME_DISPATCH_VERSION = "$$__hibernateAccessor_dispatchVersion";
	static final String DISPATCH_VERSION_DESCRIPTOR = "(Ljava/lang/Class;)I";

	static final String READER_INTERFACE_INTERNAL = fqcnToName( ValueReader.class.getName() );
	static final String WRITER_INTERFACE_INTERNAL = fqcnToName( ValueWriter.class.getName() );
	static final String INSTANTIATOR_INTERFACE_INTERNAL = fqcnToName( Instantiator.class.getName() );
	static final String FACTORY_INTERFACE_INTERNAL = fqcnToName( AccessorFactory.class.getName() );
	static final String MULTI_VALUE_READER_INTERFACE_INTERNAL = fqcnToName( MultiValueReader.class.getName() );
	static final String MULTI_VALUE_WRITER_INTERFACE_INTERNAL = fqcnToName( MultiValueWriter.class.getName() );
	static final String MULTI_VALUE_GENERATION_EXCEPTION_INTERNAL = fqcnToName( MultiValueAccessorGenerationException.class.getName() );
	static final String MEMBER_LOOKUP_DESCRIPTOR = "(Ljava/lang/String;)I";
	static final String METHOD_NAME_HOST_CLASS = "$$__hibernateAccessor_hostClass";
	static final String METHOD_NAME_FIELD_READER_INDEX = "$$__hibernateAccessor_fieldReaderIndex";
	static final String METHOD_NAME_METHOD_READER_INDEX = "$$__hibernateAccessor_methodReaderIndex";
	static final String METHOD_NAME_FIELD_WRITER_INDEX = "$$__hibernateAccessor_fieldWriterIndex";
	static final String METHOD_NAME_METHOD_WRITER_INDEX = "$$__hibernateAccessor_methodWriterIndex";
	static final String METHOD_NAME_INSTANTIATOR_INDEX = "$$__hibernateAccessor_instantiatorIndex";

	static final String PREFIX_READ_METHOD = "$$__hibernateAccessor_read";
	static final String PREFIX_WRITE_METHOD = "$$__hibernateAccessor_write";
	static final String PREFIX_CREATE_METHOD = "$$__hibernateAccessor_create";
}
