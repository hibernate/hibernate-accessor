package org.hibernate.accessor.tck.tests.primitive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import org.hibernate.accessor.ValueWriter;
import org.hibernate.accessor.tck.tests.beans.LifecycleBean;
import org.hibernate.accessor.tck.tests.beans.PrimitiveFieldBean;
import org.hibernate.accessor.tck.util.TckHelper;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

public class PrimitiveConversionMatrixTest {
	@Test
	void singleWritersMatchReflectionForEveryPrimitivePair() throws Exception {
		verifyConversions( false );
	}

	@Tag("multi-accessor")
	@Test
	void multiWritersMatchReflectionForEveryPrimitivePair() throws Exception {
		verifyConversions( true );
	}

	private void verifyConversions(boolean bulk) throws Exception {
		Object[] sources = { true, (byte) 7, (short) 7, 'A', 7, 7L, 7.5f, 7.5, "text", null };
		for ( var field : PrimitiveFieldBean.class.getDeclaredFields() ) {
			field.setAccessible( true );
			String suffix = Character.toUpperCase( field.getName().charAt( 0 ) ) + field.getName().substring( 1 );
			var setter = PrimitiveFieldBean.class.getMethod( "set" + suffix, field.getType() );
			for ( var writer : writers( field, setter, bulk ) ) {
				for ( Object source : sources ) {
					var expected = new PrimitiveFieldBean();
					var bean = new PrimitiveFieldBean();
					try {
						field.set( expected, source );
					}
					catch (IllegalArgumentException e) {
						Class<? extends RuntimeException> failure = source == null ? NullPointerException.class : ClassCastException.class;
						assertThrows( failure, () -> writer.set( bean, source ), field + " <- " + source );
						continue;
					}
					writer.set( bean, source );
					assertEquals( field.get( expected ), field.get( bean ) );
				}
			}
		}

		var field = LifecycleBean.class.getField( "value" );
		var setter = LifecycleBean.class.getMethod( "setValue", String.class );
		for ( var writer : writers( field, setter, bulk ) ) {
			var bean = new LifecycleBean();
			bean.value = "before";
			assertThrows( ClassCastException.class, () -> writer.set( bean, 42 ) );
			assertEquals( "before", bean.value );
			writer.set( bean, null );
			assertNull( bean.value );
		}
	}

	private static ValueWriter[] writers(Field field, Method setter, boolean bulk) {
		var factory = TckHelper.factory();
		if ( !bulk ) {
			return new ValueWriter[] { factory.valueWriter( field ), factory.valueWriter( setter ) };
		}
		var fieldWriter = factory.multiValueWriter( field.getDeclaringClass(), field );
		var methodWriter = factory.multiValueWriter( setter.getDeclaringClass(), setter );
		return new ValueWriter[] {
				(bean, value) -> fieldWriter.set( bean, new Object[] { value } ),
				(bean, value) -> methodWriter.set( bean, new Object[] { value } )
		};
	}
}
