package org.hibernate.accessor.asm.aot;

/** Runtime class identity for lookup and the owner of the generated static dispatch methods. */
record DispatchTarget(String declaringClass, boolean publicDeclaringClass, String owner, boolean interfaceOwner) {
	String internalOwner() {
		return GenerationUtil.fqcnToName( owner );
	}

	static DispatchTarget transformed(AotTypeMetadata host) {
		return new DispatchTarget( host.host(), host.isPublic(), host.dispatchTarget(), host.dispatchTargetIsInterface() );
	}
}
