package org.hibernate.accessor;

/**
 * Writes multiple values to an object instance in a single call.
 *
 * <p>Each element in the values array corresponds to one of the
 * {@link java.lang.reflect.Member members} (fields or methods) used
 * to create this writer, in the same order they were specified.
 *
 * <p>Obtain an instance via
 * {@link AccessorFactory#multiValueWriter(Class, java.lang.reflect.Member...)}.
 */
public interface MultiValueWriter {

	/**
	 * Sets all values on the given object instance. Each write follows the conversion
	 * rules of {@link ValueWriter#set}. Exceptions thrown by setter bodies propagate unchanged.
	 *
	 * @param instance the object to write to
	 * @param values an array of values, one per member, in declaration order
	 * @throws NullPointerException if a primitive field or parameter receives {@code null}
	 * @throws ClassCastException if a non-null value cannot be converted to the field or parameter type
	 * @throws AccessorException if the accessor infrastructure itself fails
	 */
	void set(Object instance, Object[] values);
}
