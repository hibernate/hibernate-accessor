package org.hibernate.accessor.tck.bytebuddy;

import org.hibernate.accessor.AccessorFactory;
import org.hibernate.accessor.bytebuddy.ByteBuddyAccessorFactory;
import org.hibernate.accessor.spi.AccessorConfiguration;
import org.hibernate.accessor.tck.util.AbstractPreflightTest;

class ByteBuddyPreflightTest extends AbstractPreflightTest {
	@Override
	protected AccessorFactory factory(AccessorConfiguration configuration) {
		return ByteBuddyAccessorFactory.factory( configuration );
	}
}
