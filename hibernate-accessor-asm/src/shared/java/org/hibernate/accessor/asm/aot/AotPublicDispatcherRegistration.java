package org.hibernate.accessor.asm.aot;

import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.Set;

/**
 * Requests a dispatcher alongside the factory for the listed members of a public class or interface.
 * The caller supplies binary names and JVM descriptors and ensures the members and signature types
 * are accessible to the dispatcher at runtime. Methods and fields must be instance members,
 * writable fields must be non-final, and constructors must belong to a concrete class.
 */
public record AotPublicDispatcherRegistration(  String declaringClass, boolean isInterface,
												Set<AotMemberMetadata> readers, Set<AotMemberMetadata> writers, Set<AotConstructorMetadata> constructors)
		implements AotRegistration {
	public AotPublicDispatcherRegistration {
		ClassDesc.of( declaringClass );
		readers = Set.copyOf( readers );
		writers = Set.copyOf( writers );
		constructors = Set.copyOf( constructors );
		for ( var reader : readers ) {
			validateMember( declaringClass, isInterface, reader, false );
		}
		for ( var writer : writers ) {
			validateMember( declaringClass, isInterface, writer, true );
		}
		for ( var ctor : constructors ) {
			var descriptor = MethodTypeDesc.ofDescriptor( ctor.descriptor() );
			if ( isInterface
					|| !declaringClass.equals( ctor.declaringClass() ) || !declaringClass.equals( ctor.host() )
					|| !descriptor.returnType().descriptorString().equals( "V" )
					|| descriptor.parameterCount() != ctor.parameters().size() ) {
				throw invalid( ctor );
			}
			for ( int i = 0; i < descriptor.parameterCount(); i++ ) {
				var type = descriptor.parameterType( i );
				var parameter = ctor.parameters().get( i );
				if ( !type.descriptorString().equals( parameter.descriptor() ) || type.isPrimitive() != parameter.isPrimitive() ) {
					throw invalid( ctor );
				}
			}
		}
	}

	private static void validateMember(String declaringClass, boolean isInterface, AotMemberMetadata member, boolean write) {
		if ( !declaringClass.equals( member.declaringClass() ) ) {
			throw invalid( member );
		}
		ClassDesc valueType;
		if ( member instanceof AotMethodMetadata method ) {
			var descriptor = MethodTypeDesc.ofDescriptor( method.descriptor() );
			if ( method.isInterface() != isInterface
					|| !descriptor.returnType().descriptorString().equals( method.returnDescriptor() )
					|| descriptor.parameterCount() != ( write ? 1 : 0 ) || method.name().startsWith( "<" ) ) {
				throw invalid( member );
			}
			valueType = write ? descriptor.parameterType( 0 ) : descriptor.returnType();
		}
		else {
			if ( isInterface ) {
				throw invalid( member );
			}
			valueType = ClassDesc.ofDescriptor( member.descriptor() );
		}
		if ( valueType.descriptorString().equals( "V" ) || valueType.isPrimitive() != member.isPrimitive() ) {
			throw invalid( member );
		}
	}

	private static IllegalArgumentException invalid(Object member) {
		return new IllegalArgumentException( "Invalid public dispatcher registration: " + member );
	}
}
