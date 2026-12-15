package org.hibernate.accessor.asm.aot;

/** One declaring type in the ordered input to the generated accessor factory. */
public sealed interface AotRegistration permits AotTypeMetadata, AotPublicDispatcherRegistration {
	String declaringClass();
}
