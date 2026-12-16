package org.hibernate.accessor.logging.impl;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Member;
import java.util.Locale;

import org.hibernate.accessor.AccessorException;
import org.hibernate.accessor.IncompatibleAotFormatException;

import org.jboss.logging.Logger;
import org.jboss.logging.annotations.Cause;
import org.jboss.logging.annotations.Message;
import org.jboss.logging.annotations.MessageLogger;
import org.jboss.logging.annotations.ValidIdRange;
import org.jboss.logging.annotations.ValidIdRanges;

@MessageLogger(projectCode = "HACCESSOR")
@ValidIdRanges({
		@ValidIdRange(min = 1, max = 10_000),
})
public interface CoreLog {

	String CATEGORY_NAME = "org.hibernate.accessor";

	CoreLog INSTANCE = Logger.getMessageLogger( MethodHandles.lookup(), CoreLog.class, CATEGORY_NAME, Locale.ROOT );

	@Message(id = 1,
			value = "Exception while invoking '%1$s' on '%2$s': %3$s.")
	AccessorException errorInvokingMember(Member member, String componentAsString,
			@Cause Throwable cause, String causeMessage);

	@Message(id = 2,
			value = "Exception while invoking '%1$s' on '%2$s': %3$s.")
	AccessorException errorInvokingHandle(MethodHandle handle, String componentAsString,
			@Cause Throwable cause, String causeMessage);

	@Message(id = 3,
			value = "Exception while creating '%1$s': %2$s.")
	AccessorException errorCreatingHandle(Member handle,
			@Cause Throwable cause, String causeMessage);

	@Message(id = 4,
			value = "Incompatible AOT runtime API for factory '%1$s'. Generated code requires version %2$d. "
					+ "The runtime supports %3$d through %4$d. Regenerate all AOT artifacts with a compatible generator.")
	IncompatibleAotFormatException incompatibleAotRuntime(String factory, int version, int minimum, int maximum);

	@Message(id = 5,
			value = "Incompatible AOT dispatch format for '%1$s'. The target reports version %2$d. "
					+ "The factory supports %3$d through %4$d. Regenerate all AOT artifacts with a compatible generator.")
	IncompatibleAotFormatException incompatibleAotDispatch(String type, int version, int minimum, int maximum);

	@Message(id = 6,
			value = "AOT dispatch marker for '%1$s' belongs to a different declaring class. "
					+ "The factory supports %2$d through %3$d. Regenerate all AOT artifacts with a compatible generator.")
	IncompatibleAotFormatException aotDeclaringClassMismatch(String type, int minimum, int maximum);

}
