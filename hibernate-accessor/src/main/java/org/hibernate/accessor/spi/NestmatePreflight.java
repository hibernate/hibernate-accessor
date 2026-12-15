package org.hibernate.accessor.spi;

import org.hibernate.accessor.AccessorException;

/**
 * Checks lookup access and dependency identity in the target loader before a backend
 * generates or dumps nestmate bytecode.
 */
public final class NestmatePreflight {
	private final AccessContext access;
	private final Class<?> bulkAccessor;

	public NestmatePreflight(AccessContext access, Class<?> bulkAccessor) {
		this.access = access;
		this.bulkAccessor = bulkAccessor;
	}

	public void checkBulk(Class<?> target) {
		check( target, bulkAccessor, BulkAccessorMetadata.class, AccessorException.class );
	}

	public void check(Class<?> target, Class<?>... dependencies) {
		try {
			ClassLoader loader = target.getClassLoader();
			for ( Class<?> dependency : dependencies ) {
				if ( Class.forName( dependency.getName(), false, loader ) != dependency ) {
					throw new AccessorException( "Incompatible " + dependency.getName() + " in loader of " + target.getName() );
				}
			}
			access.privateLookup( target );
		}
		catch (ClassNotFoundException | IllegalAccessException e) {
			throw new AccessorException( "Cannot define accessor for " + target.getName(), e );
		}
	}
}
