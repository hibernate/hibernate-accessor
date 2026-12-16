package org.hibernate.accessor.spi;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Members used while generating a bulk accessor. The switch cases and metadata
 * must use the same array order.
 */
public record BulkAccessorMembers(Field[] fields, Method[] getterMethods, Method[] setterMethods, Constructor<?>[] constructors) {

	public static BulkAccessorMembers of(Class<?> declaringClass) {
		Field[] fields = Arrays.stream( declaringClass.getDeclaredFields() )
				.filter( field -> !Modifier.isStatic( field.getModifiers() ) )
				.toArray( Field[]::new );

		var getters = new ArrayList<Method>();
		var setters = new ArrayList<Method>();
		for ( Method method : declaringClass.getDeclaredMethods() ) {
			if ( Modifier.isStatic( method.getModifiers() ) ) {
				continue;
			}
			if ( method.getParameterCount() == 0 && method.getReturnType() != void.class ) {
				getters.add( method );
			}
			else if ( method.getParameterCount() == 1 ) {
				setters.add( method );
			}
		}

		return new BulkAccessorMembers(
				fields, getters.toArray( Method[]::new ), setters.toArray( Method[]::new ), declaringClass.getDeclaredConstructors()
		);
	}
}
