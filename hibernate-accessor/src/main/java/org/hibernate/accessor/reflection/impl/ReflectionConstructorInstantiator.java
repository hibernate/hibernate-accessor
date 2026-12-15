package org.hibernate.accessor.reflection.impl;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.Objects;

import org.hibernate.accessor.Instantiator;
import org.hibernate.accessor.impl.AccessorThrowables;
import org.hibernate.accessor.logging.impl.CoreLog;
import org.hibernate.accessor.spi.AccessContext;
import org.hibernate.accessor.spi.MemberValidation;

public class ReflectionConstructorInstantiator<T> implements Instantiator<T> {

	private final Constructor<T> constructor;

	ReflectionConstructorInstantiator(Constructor<T> constructor, AccessContext access) {
		this.constructor = constructor;
		access.makeAccessible( constructor );
	}

	@Override
	public T create(Object... args) {
		try {
			return constructor.newInstance( args );
		}
		catch (IllegalArgumentException e) {
			checkArguments( args );
			throw CoreLog.INSTANCE.errorInvokingMember( constructor, Arrays.toString( args ), e, e.getMessage() );
		}
		catch (InstantiationException | IllegalAccessException e) {
			throw CoreLog.INSTANCE.errorInvokingMember( constructor, Arrays.toString( args ), e, e.getMessage() );
		}
		catch (InvocationTargetException e) {
			Throwable thrown = e.getCause();
			if ( thrown == null ) {
				throw CoreLog.INSTANCE.errorInvokingMember( constructor, Arrays.toString( args ), e, e.getMessage() );
			}
			throw AccessorThrowables.sneakyThrow( thrown );
		}
	}

	// Reflection reports both arity and conversion failures as IllegalArgumentException.
	// Diagnose only rejected calls. Exceptions from the constructor body arrive via InvocationTargetException.
	private void checkArguments(Object[] args) {
		MemberValidation.validateConstructorArity( args, constructor.getParameterCount() );
		Class<?>[] types = constructor.getParameterTypes();
		for ( int i = 0; i < types.length; i++ ) {
			Class<?> type = types[i];
			Object value = args[i];
			if ( !type.isPrimitive() ) {
				type.cast( value );
			}
			else {
				if ( value == null ) {
					throw new NullPointerException( "Cannot unbox null as " + type.getName() );
				}
				try {
					// Array.set applies the same unboxing and widening rules as Constructor.newInstance.
					Array.set( Array.newInstance( type, 1 ), 0, value );
				}
				catch (IllegalArgumentException e) {
					throw new ClassCastException( "Cannot convert " + value.getClass().getName() + " to " + type.getName() );
				}
			}
		}
	}

	@Override
	public String toString() {
		return getClass().getSimpleName() + "[" + constructor + "]";
	}

	@Override
	public int hashCode() {
		return constructor.hashCode();
	}

	@Override
	public boolean equals(Object obj) {
		if ( obj == null || !obj.getClass().equals( getClass() ) ) {
			return false;
		}
		ReflectionConstructorInstantiator<?> other = (ReflectionConstructorInstantiator<?>) obj;
		return Objects.equals( constructor, other.constructor );
	}
}
