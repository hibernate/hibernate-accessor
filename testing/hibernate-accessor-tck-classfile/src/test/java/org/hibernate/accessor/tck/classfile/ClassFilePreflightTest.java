package org.hibernate.accessor.tck.classfile;

import org.hibernate.accessor.AccessorFactory;
import org.hibernate.accessor.spi.AccessorConfiguration;
import org.hibernate.accessor.tck.util.AbstractPreflightTest;

class ClassFilePreflightTest extends AbstractPreflightTest {
	@Override
	protected AccessorFactory factory(AccessorConfiguration configuration) {
		return AccessorFactory.classFile( configuration );
	}
}
