package org.hibernate.accessor.spi;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import org.hibernate.accessor.AccessorException;
import org.hibernate.accessor.AccessorFactory;
import org.hibernate.accessor.Instantiator;

/**
 * Shared validation for {@link Member} arguments passed to
 * {@link AccessorFactory} methods and arguments passed to constructor accessors.
 */
public final class MemberValidation {

	private MemberValidation() {
	}

	/**
	 * Returns the generated instantiator for a concrete class. For an abstract class,
	 * reports the failure at {@link Instantiator#create} without executing a JVM
	 * {@code new} instruction that would throw {@link InstantiationError}.
	 */
	public static <T> Instantiator<T> validateInstantiator(Instantiator<T> instantiator, Constructor<T> constructor) {
		Class<T> type = constructor.getDeclaringClass();
		if ( Modifier.isAbstract( type.getModifiers() ) ) {
			return args -> {
				throw new AccessorException( "Cannot instantiate abstract class " + type.getName() );
			};
		}
		return instantiator;
	}

	/**
	 * Validates the argument count before invoking the constructor.
	 *
	 * @throws AccessorException if the argument count does not match the constructor's parameter count
	 */
	public static void validateConstructorArity(Object[] arguments, int parameterCount) {
		if ( ( arguments == null ? 0 : arguments.length ) != parameterCount ) {
			throw new AccessorException( "Expected " + parameterCount + " constructor arguments" );
		}
	}

	/**
	 * Validates that the given member is an instance (non-static) member.
	 *
	 * @throws AccessorException if the member is static
	 */
	public static void validateInstanceMember(Member member) {
		if ( Modifier.isStatic( member.getModifiers() ) ) {
			throw new AccessorException(
					"Static member '" + member.getName() + "' on " + member.getDeclaringClass().getName()
							+ " cannot be used as an instance accessor"
			);
		}
	}

	/**
	 * Validates that the given method is suitable for reading (i.e. is a getter).
	 *
	 * @throws AccessorException if the method has parameters or returns void
	 */
	public static void validateReaderMethod(Method method) {
		validateInstanceMember( method );
		if ( method.getParameterCount() != 0 ) {
			throw new AccessorException(
					"Method '" + method.getName() + "' on " + method.getDeclaringClass().getName()
							+ " cannot be used as a reader: expected 0 parameters, found " + method.getParameterCount()
			);
		}
		if ( method.getReturnType() == void.class ) {
			throw new AccessorException(
					"Method '" + method.getName() + "' on " + method.getDeclaringClass().getName()
							+ " cannot be used as a reader: returns void"
			);
		}
	}

	/**
	 * Validates that the given method is suitable for writing (i.e. is a setter).
	 *
	 * @throws AccessorException if the method does not have exactly one parameter
	 */
	public static void validateWriterMethod(Method method) {
		validateInstanceMember( method );
		if ( method.getParameterCount() != 1 ) {
			throw new AccessorException(
					"Method '" + method.getName() + "' on " + method.getDeclaringClass().getName()
							+ " cannot be used as a writer: expected 1 parameter, found " + method.getParameterCount()
			);
		}
	}

	/**
	 * Validates that the given member is a {@link Field} or a getter {@link Method}.
	 *
	 * @throws IllegalArgumentException if the member is not a Field or Method
	 * @throws AccessorException if the member is a Method that is not a valid getter
	 */
	public static void validateReaderMember(Member member) {
		validateInstanceMember( member );
		if ( member instanceof Field ) {
			return;
		}
		if ( member instanceof Method method ) {
			validateReaderMethod( method );
			return;
		}
		throw new IllegalArgumentException( "Unsupported member type: " + member.getClass().getName() );
	}

	/**
	 * Validates that the given member is a {@link Field} or a setter {@link Method}.
	 *
	 * @throws IllegalArgumentException if the member is not a Field or Method
	 * @throws AccessorException if the member is a Method that is not a valid setter
	 */
	public static void validateWriterMember(Member member) {
		validateInstanceMember( member );
		if ( member instanceof Field ) {
			return;
		}
		if ( member instanceof Method method ) {
			validateWriterMethod( method );
			return;
		}
		throw new IllegalArgumentException( "Unsupported member type: " + member.getClass().getName() );
	}

	/**
	 * Validates that the given member is declared on the concrete class or one of its supertypes.
	 *
	 * @param declaringClass the concrete class whose instances will be accessed
	 * @param member the member to validate
	 * @throws IllegalArgumentException if the member is not declared on the class or any of its supertypes
	 */
	public static void validateMemberDeclaringType(Class<?> declaringClass, Member member) {
		if ( !member.getDeclaringClass().isAssignableFrom( declaringClass ) ) {
			throw new IllegalArgumentException(
					"Member '" + member.getName() + "' is declared on " + member.getDeclaringClass().getName()
							+ " which is not a supertype of " + declaringClass.getName()
			);
		}
	}
}
