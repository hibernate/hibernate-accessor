package org.hibernate.accessor.classfile.impl;

import org.hibernate.accessor.AccessorException;
import org.hibernate.accessor.classfile.spi.ClassFileBulkAccessor;
import org.hibernate.accessor.spi.BulkAccessorMembers;
import org.hibernate.accessor.spi.BulkAccessorMetadata;
import org.hibernate.accessor.spi.BytecodeDumper;
import org.hibernate.accessor.spi.CrossClassLoaderLookupBridge;

final class ClassFileBulkAccessorBuilder {

	private ClassFileBulkAccessorBuilder() {
	}

	static ClassFileBulkAccessor create(Class<?> declaringClass, CrossClassLoaderLookupBridge lookupBridge, java.lang.invoke.MethodHandles.Lookup callerLookup, BytecodeDumper bytecodeDumper) {
		BulkAccessorMembers members = BulkAccessorMembers.of( declaringClass );
		byte[] bytecode = ClassFileBulkAccessorClassGenerator.generate( declaringClass, members );
		bytecodeDumper.dump( declaringClass.getName().replace( '.', '/' ) + "$$HibernateAccessor", bytecode );

		try {
			BulkAccessorMetadata metadata = BulkAccessorMetadata.from( members );
			return (ClassFileBulkAccessor) lookupBridge.defineAccessor(
					callerLookup, declaringClass, bytecode, new Class<?>[] { BulkAccessorMetadata.class }, metadata );
		}
		catch (Exception e) {
			throw new AccessorException( "Failed to create bulk accessor for " + declaringClass.getName(), e );
		}
	}
}
