package org.hibernate.accessor.spi;

import org.hibernate.accessor.logging.impl.CoreLog;

/**
 * Compatibility checks called directly by generated factories. Keep these entry points
 * linkable across supported formats, including when other core SPI signatures change.
 */
public final class AotCompatibility {
	// Accept only runtime API versions whose emitted core calls are still supported.
	// Keep in sync with the generator's runtime API version when introducing a new contract.
	private static final int MIN_RUNTIME_API_VERSION = 1;
	private static final int MAX_RUNTIME_API_VERSION = 1;

	private AotCompatibility() {
	}

	/** Check the factory's embedded runtime requirement before publishing its singleton. */
	public static void verifyRuntime(Class<?> factory, int version) {
		if ( version < MIN_RUNTIME_API_VERSION || version > MAX_RUNTIME_API_VERSION ) {
			throw CoreLog.INSTANCE.incompatibleAotRuntime( factory.getName(), version,
					MIN_RUNTIME_API_VERSION, MAX_RUNTIME_API_VERSION );
		}
	}

	/** The generated factory supplies the dispatch range it knows how to use. */
	public static void verifyDispatch(Class<?> declaringClass, int version, int minimum, int maximum) {
		if ( version == 0 ) {
			throw CoreLog.INSTANCE.aotDeclaringClassMismatch( declaringClass.getName(), minimum, maximum );
		}
		if ( version < minimum || version > maximum ) {
			throw CoreLog.INSTANCE.incompatibleAotDispatch( declaringClass.getName(), version, minimum, maximum );
		}
	}
}
