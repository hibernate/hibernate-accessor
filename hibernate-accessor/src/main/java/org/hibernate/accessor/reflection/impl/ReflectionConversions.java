package org.hibernate.accessor.reflection.impl;

import java.lang.reflect.Array;

final class ReflectionConversions {
	private ReflectionConversions() {
	}

	// Diagnose rejected arguments only after reflection reports IllegalArgumentException.
	// The JVM already makes this distinction when casting and unboxing generated calls.
	static void checkArgument(Class<?> type, Object value) {
		if ( !type.isPrimitive() ) {
			type.cast( value );
			return;
		}
		if ( value == null ) {
			throw new NullPointerException( "Cannot unbox null as " + type.getName() );
		}
		try {
			// Array.set applies the same unboxing and widening rules as reflective invocation.
			Array.set( Array.newInstance( type, 1 ), 0, value );
		}
		catch (IllegalArgumentException e) {
			throw new ClassCastException( "Cannot convert " + value.getClass().getName() + " to " + type.getName() );
		}
	}
}
