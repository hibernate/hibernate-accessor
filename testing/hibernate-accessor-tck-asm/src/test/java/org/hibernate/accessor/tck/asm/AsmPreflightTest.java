package org.hibernate.accessor.tck.asm;

import org.hibernate.accessor.AccessorFactory;
import org.hibernate.accessor.asm.AsmAccessorFactory;
import org.hibernate.accessor.spi.AccessorConfiguration;
import org.hibernate.accessor.tck.util.AbstractPreflightTest;

class AsmPreflightTest extends AbstractPreflightTest {
	@Override
	protected AccessorFactory factory(AccessorConfiguration configuration) {
		return AsmAccessorFactory.factory( configuration );
	}
}
