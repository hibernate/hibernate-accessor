package org.hibernate.accessor.asm.impl;

import org.hibernate.accessor.AccessorException;
import org.hibernate.accessor.asm.spi.AsmBulkAccessor;
import org.hibernate.accessor.spi.BulkAccessorMembers;
import org.hibernate.accessor.spi.BulkAccessorMetadata;
import org.hibernate.accessor.spi.BytecodeDumper;
import org.hibernate.accessor.spi.CrossClassLoaderLookupBridge;

import org.objectweb.asm.Type;

final class AsmBulkAccessorBuilder {

	private AsmBulkAccessorBuilder() {
	}

	static AsmBulkAccessor create(Class<?> declaringClass, CrossClassLoaderLookupBridge lookupBridge, java.lang.invoke.MethodHandles.Lookup callerLookup, BytecodeDumper bytecodeDumper) {
		BulkAccessorMembers members = BulkAccessorMembers.of( declaringClass );
		byte[] bytecode = AsmBulkAccessorClassGenerator.generate( declaringClass, members );
		bytecodeDumper.dump( Type.getInternalName( declaringClass ) + "$$HibernateAccessor", bytecode );

		try {
			BulkAccessorMetadata metadata = BulkAccessorMetadata.from( members );
			return (AsmBulkAccessor) lookupBridge.defineAccessor(
					callerLookup, declaringClass, bytecode, new Class<?>[] { BulkAccessorMetadata.class }, metadata );
		}
		catch (Exception e) {
			throw new AccessorException( "Failed to create bulk accessor for " + declaringClass.getName(), e );
		}
	}
}
