package org.hibernate.accessor.tck.tests.overloaded;

import static java.lang.constant.ConstantDescs.CD_String;
import static java.lang.constant.ConstantDescs.CD_int;
import static java.lang.constant.ConstantDescs.MTD_void;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.util.Arrays;

import org.hibernate.accessor.tck.tests.beans.LifecycleBean;
import org.hibernate.accessor.tck.util.TckHelper;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("runtime-class-definition")
public class SameNameFieldsTest {

	@Test
	@Tag("multi-accessor")
	void distinguishesFieldsByDescriptor() throws Exception {
		var factory = TckHelper.factory();
		Class<?> type = defineBean();
		Object bean = type.getConstructor().newInstance();
		Field number = fieldOfType( type, int.class );
		Field text = fieldOfType( type, String.class );

		factory.valueWriter( number ).set( bean, 42 );
		factory.valueWriter( text ).set( bean, "text" );
		assertEquals( 42, factory.valueReader( number ).get( bean ) );
		assertEquals( "text", factory.valueReader( text ).get( bean ) );

		// Including an inherited field exercises bulk lookup even with per-member generation.
		Field parent = LifecycleBean.class.getField( "value" );
		Object[] values = { "parent", 7, "child" };
		factory.multiValueWriter( type, parent, number, text ).set( bean, values );
		assertArrayEquals( values, factory.multiValueReader( type, parent, number, text ).get( bean ) );
		assertEquals( 7, number.get( bean ) );
		assertEquals( "child", text.get( bean ) );
	}

	private static Field fieldOfType(Class<?> type, Class<?> fieldType) {
		return Arrays.stream( type.getDeclaredFields() )
				.filter( field -> field.getType() == fieldType )
				.findFirst().orElseThrow();
	}

	// Java source cannot declare two fields with the same name in one class.
	private static Class<?> defineBean() throws IllegalAccessException {
		var name = ClassDesc.of( SameNameFieldsTest.class.getName() + "Bean" );
		var parent = ClassDesc.of( LifecycleBean.class.getName() );
		byte[] bytes = ClassFile.of().build( name, builder -> {
			builder.withSuperclass( parent );
			builder.withField( "value", CD_int, ClassFile.ACC_PUBLIC );
			builder.withField( "value", CD_String, ClassFile.ACC_PUBLIC );
			builder.withMethodBody( "<init>", MTD_void, ClassFile.ACC_PUBLIC, code -> {
				code.aload( 0 );
				code.invokespecial( parent, "<init>", MTD_void );
				code.return_();
			} );
		} );
		return MethodHandles.lookup().defineClass( bytes );
	}
}
