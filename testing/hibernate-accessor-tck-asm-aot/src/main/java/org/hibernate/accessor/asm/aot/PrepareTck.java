package org.hibernate.accessor.asm.aot;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.hibernate.accessor.testing.aot.asm.AsmAotProcessor;

/** Build entry point; selection policy belongs to the TCK runner, not the processor. */
public final class PrepareTck {
	public static void main(String[] args) throws Exception {
		new AsmAotProcessor( new GenerationNames( "tckgenerated.Factory", "tckgenerated.Reader",
				"tckgenerated.Writer", "tckgenerated.Instantiator" ) )
				.process( Path.of( args[0] ), Path.of( args[1] ),
						name -> name.startsWith( "org.hibernate.accessor.tck.tests." )
								&& !name.endsWith( "Test" ) && !name.endsWith( "package-info" ),
						List.of( constructorTarget( "java.lang.String", "Ljava/lang/String;", false ),
								constructorTarget( "java.math.BigDecimal", "J", true ) ),
						false );
	}

	static AotPublicDispatcherRegistration constructorTarget(String type, String descriptor, boolean primitive) {
		var ctor = new AotConstructorMetadata( type, type, "(" + descriptor + ")V",
				List.of( new AotParameterMetadata( "arg", descriptor, primitive ) ) );
		return new AotPublicDispatcherRegistration( type, false, Set.of(), Set.of(), Set.of( ctor ) );
	}
}
