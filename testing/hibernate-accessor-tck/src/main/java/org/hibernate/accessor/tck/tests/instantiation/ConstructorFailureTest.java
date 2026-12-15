package org.hibernate.accessor.tck.tests.instantiation;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.hibernate.accessor.AccessorException;
import org.hibernate.accessor.tck.util.TckHelper;

import org.junit.jupiter.api.Test;

public class ConstructorFailureTest {
	public abstract static class AbstractBean {
	}

	public static class FailingBean {
		public static final RuntimeException FAILURE = new IllegalArgumentException( "constructor failure" );

		public FailingBean() {
			throw FAILURE;
		}
	}

	public static class CheckedFailingBean {
		public static final InstantiationException FAILURE = new InstantiationException( "checked constructor failure" );

		public CheckedFailingBean() throws InstantiationException {
			throw FAILURE;
		}
	}

	public static class ErrorFailingBean {
		public static final Error FAILURE = new AssertionError( "constructor error" );

		public ErrorFailingBean() {
			throw FAILURE;
		}
	}

	@Test
	void abstractClassInstantiationThrowsAccessorException() throws Exception {
		var instantiator = TckHelper.factory().instantiator( AbstractBean.class.getConstructor() );
		assertThrows( AccessorException.class, instantiator::create );
	}

	@Test
	void instantiationExceptionFromConstructorBodyPropagatesUnchanged() throws Exception {
		var instantiator = TckHelper.factory().instantiator( CheckedFailingBean.class.getConstructor() );
		Throwable thrown = assertThrows( InstantiationException.class, instantiator::create );
		assertSame( CheckedFailingBean.FAILURE, thrown );
	}

	@Test
	void runtimeConstructorFailurePropagatesUnchanged() throws Exception {
		var instantiator = TckHelper.factory().instantiator( FailingBean.class.getConstructor() );
		Throwable thrown = assertThrows( RuntimeException.class, instantiator::create );
		assertSame( FailingBean.FAILURE, thrown );
	}

	@Test
	void constructorErrorPropagatesUnchanged() throws Exception {
		var instantiator = TckHelper.factory().instantiator( ErrorFailingBean.class.getConstructor() );
		assertSame( ErrorFailingBean.FAILURE, assertThrows( Error.class, instantiator::create ) );
	}
}
