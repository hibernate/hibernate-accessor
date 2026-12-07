package org.hibernate.accessor.asm.aot;

/** Packaged unchanged beside the transformed test hosts. */
public class PublicBean {
	public long value;
	public final long constant = 1;

	public long get() {
		return value;
	}

	public void set(long value) {
		this.value = value;
	}
}
