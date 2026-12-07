package org.hibernate.accessor.tck.tests.instantiation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Constructor;
import java.math.BigDecimal;

import org.hibernate.accessor.AccessorFactory;
import org.hibernate.accessor.Instantiator;
import org.hibernate.accessor.tck.tests.beans.SimpleRecord;
import org.hibernate.accessor.tck.util.TckHelper;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Constructor with arguments")
public class ConstructorWithArgsTest {

	private AccessorFactory factory;

	@BeforeAll
	void setup() {
		factory = TckHelper.factory();
	}

	@Test
	void constructsJdkString() throws Exception {
		String input = "union";
		String copy = factory.instantiator( String.class.getConstructor( String.class ) ).create( input );
		assertEquals( input, copy );
		assertNotSame( input, copy );
	}

	@Test
	void constructsJdkNumber() throws Exception {
		var constructor = BigDecimal.class.getConstructor( long.class );
		assertEquals( BigDecimal.valueOf( 42 ), factory.instantiator( constructor ).create( 42L ) );
	}

	@Test
	void testTwoArgConstructor() throws Exception {
		Constructor<SimpleRecord> ctor = SimpleRecord.class.getDeclaredConstructor( String.class, int.class );
		ctor.setAccessible( true );
		Instantiator<SimpleRecord> instantiator = factory.instantiator( ctor );

		SimpleRecord record = instantiator.create( "hello", 42 );
		assertNotNull( record );
		assertEquals( "hello", record.name() );
		assertEquals( 42, record.value() );
	}

	@Test
	void testConstructorWithNullStringArg() throws Exception {
		Constructor<SimpleRecord> ctor = SimpleRecord.class.getDeclaredConstructor( String.class, int.class );
		ctor.setAccessible( true );
		Instantiator<SimpleRecord> instantiator = factory.instantiator( ctor );

		SimpleRecord record = instantiator.create( null, 0 );
		assertNotNull( record );
		assertNull( record.name() );
		assertEquals( 0, record.value() );
	}

	@Test
	void testConstructorWithDifferentValues() throws Exception {
		Constructor<SimpleRecord> ctor = SimpleRecord.class.getDeclaredConstructor( String.class, int.class );
		ctor.setAccessible( true );
		Instantiator<SimpleRecord> instantiator = factory.instantiator( ctor );

		SimpleRecord r1 = instantiator.create( "first", 1 );
		SimpleRecord r2 = instantiator.create( "second", 2 );

		assertEquals( "first", r1.name() );
		assertEquals( 1, r1.value() );
		assertEquals( "second", r2.name() );
		assertEquals( 2, r2.value() );
	}
}
