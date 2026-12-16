package org.hibernate.accessor.asm.aot;

import static org.hibernate.accessor.asm.aot.GenerationUtil.emitStringSwitch;
import static org.hibernate.accessor.asm.aot.GenerationUtil.pushIntConst;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.AOT_COMPATIBILITY_INTERNAL;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.FACTORY_INTERFACE_INTERNAL;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.GENERATED_CLASS_VERSION;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.INSTANTIATOR_INTERFACE_INTERNAL;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.MEMBER_LOOKUP_DESCRIPTOR;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.METHOD_NAME_FIELD_READER_INDEX;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.METHOD_NAME_FIELD_WRITER_INDEX;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.METHOD_NAME_HOST_CLASS;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.METHOD_NAME_INSTANTIATOR_INDEX;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.METHOD_NAME_METHOD_READER_INDEX;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.METHOD_NAME_METHOD_WRITER_INDEX;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.MULTI_VALUE_GENERATION_EXCEPTION_INTERNAL;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.MULTI_VALUE_READER_INTERFACE_INTERNAL;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.MULTI_VALUE_WRITER_INTERFACE_INTERNAL;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.READER_INTERFACE_INTERNAL;
import static org.hibernate.accessor.asm.aot.GeneratorConstants.WRITER_INTERFACE_INTERNAL;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Generates the accessor factory that resolves class and member names to shared accessor implementation instances.
 * Name matches are checked against declaring-class identity before selecting an AOT accessor.
 * The caller installs generated classes and transforms hosts before loading them.
 */
class FactoryGenerator implements Opcodes {

	private final String FACTORY_IMPLEMENTATION_INTERNAL;
	private final int stringChunkSize;
	private final GenerationNames names;

	private final Map<String, Integer> classIndexes = new LinkedHashMap<>();
	private final List<DispatchTarget> targets;

	FactoryGenerator(GenerationNames names, int stringChunkSize, List<DispatchTarget> targets) {
		this.names = names;
		this.stringChunkSize = stringChunkSize;
		this.targets = List.copyOf( targets );
		FACTORY_IMPLEMENTATION_INTERNAL = names.factory().replace( '.', '/' );
		for ( int i = 0; i < targets.size(); i++ ) {
			String declaringClass = targets.get( i ).declaringClass();
			if ( classIndexes.putIfAbsent( declaringClass, i ) != null ) {
				throw new IllegalArgumentException( "Duplicate accessor target: " + declaringClass );
			}
		}
	}

	byte[] generate(boolean withFallback) {
		ClassWriter cw = new ClassWriter( ClassWriter.COMPUTE_FRAMES );

		cw.visit( GENERATED_CLASS_VERSION, ACC_PUBLIC | ACC_SUPER, FACTORY_IMPLEMENTATION_INTERNAL, null,
				"java/lang/Object", new String[] { FACTORY_INTERFACE_INTERNAL } );

		// Static singleton reference initialized by create().
		cw.visitField( ACC_PRIVATE | ACC_STATIC | ACC_VOLATILE, "INSTANCE", "L" + FACTORY_INTERFACE_INTERNAL + ";", null, null )
				.visitEnd();

		if ( withFallback ) {
			cw.visitField( ACC_PRIVATE | ACC_FINAL, "fallback", "L" + FACTORY_INTERFACE_INTERNAL + ";", null, null ).visitEnd();
		}

		generateKeyHelpers( cw );
		generateConstructor( cw, withFallback );
		generateCreateMethod( cw, withFallback );

		List<String> classNames = List.copyOf( classIndexes.keySet() );
		generateAccessor( cw, withFallback, "valueReader", "java/lang/reflect/Field",
				METHOD_NAME_FIELD_READER_INDEX, READER_INTERFACE_INTERNAL, classNames );
		generateAccessor( cw, withFallback, "valueReader", "java/lang/reflect/Method",
				METHOD_NAME_METHOD_READER_INDEX, READER_INTERFACE_INTERNAL, classNames );
		generateAccessor( cw, withFallback, "valueWriter", "java/lang/reflect/Field",
				METHOD_NAME_FIELD_WRITER_INDEX, WRITER_INTERFACE_INTERNAL, classNames );
		generateAccessor( cw, withFallback, "valueWriter", "java/lang/reflect/Method",
				METHOD_NAME_METHOD_WRITER_INDEX, WRITER_INTERFACE_INTERNAL, classNames );
		generateAccessor( cw, withFallback, "instantiator", "java/lang/reflect/Constructor",
				METHOD_NAME_INSTANTIATOR_INDEX, INSTANTIATOR_INTERFACE_INTERNAL, classNames );
		generateMultiValueAccessor( cw, "multiValueReader", MULTI_VALUE_READER_INTERFACE_INTERNAL );
		generateMultiValueAccessor( cw, "multiValueWriter", MULTI_VALUE_WRITER_INTERFACE_INTERNAL );

		cw.visitEnd();
		return cw.toByteArray();
	}

	// These helpers are emitted into the factory so no generator utility is needed at runtime.
	private static void generateKeyHelpers(ClassWriter cw) {
		MethodVisitor mv = cw.visitMethod( ACC_PRIVATE | ACC_STATIC, "memberKey",
				"(Ljava/lang/reflect/Member;)Ljava/lang/String;", null, null );
		mv.visitCode();
		mv.visitVarInsn( ALOAD, 0 );
		mv.visitMethodInsn( INVOKEINTERFACE, "java/lang/reflect/Member", "getName", "()Ljava/lang/String;", true );
		mv.visitVarInsn( ASTORE, 1 );
		mv.visitVarInsn( ALOAD, 0 );
		mv.visitTypeInsn( INSTANCEOF, "java/lang/reflect/Method" );
		Label field = new Label();
		mv.visitJumpInsn( IFEQ, field );
		mv.visitVarInsn( ALOAD, 0 );
		mv.visitTypeInsn( CHECKCAST, "java/lang/reflect/Method" );
		mv.visitVarInsn( ASTORE, 2 );
		mv.visitVarInsn( ALOAD, 1 );
		mv.visitVarInsn( ALOAD, 2 );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/reflect/Method", "getReturnType", "()Ljava/lang/Class;", false );
		mv.visitVarInsn( ALOAD, 2 );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/reflect/Method", "getParameterTypes", "()[Ljava/lang/Class;", false );
		emitDescriptor( mv );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false );
		mv.visitInsn( ARETURN );
		mv.visitLabel( field );
		mv.visitVarInsn( ALOAD, 1 );
		mv.visitLdcInsn( AotFieldMetadata.KEY_SEPARATOR );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false );
		mv.visitVarInsn( ALOAD, 0 );
		mv.visitTypeInsn( CHECKCAST, "java/lang/reflect/Field" );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/reflect/Field", "getType", "()Ljava/lang/Class;", false );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/Class", "descriptorString", "()Ljava/lang/String;", false );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false );
		mv.visitInsn( ARETURN );
		mv.visitMaxs( 0, 0 );
		mv.visitEnd();

		mv = cw.visitMethod( ACC_PRIVATE | ACC_STATIC, "constructorDescriptor",
				"(Ljava/lang/reflect/Constructor;)Ljava/lang/String;", null, null );
		mv.visitCode();
		mv.visitFieldInsn( GETSTATIC, "java/lang/Void", "TYPE", "Ljava/lang/Class;" );
		mv.visitVarInsn( ALOAD, 0 );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/reflect/Constructor", "getParameterTypes", "()[Ljava/lang/Class;", false );
		emitDescriptor( mv );
		mv.visitInsn( ARETURN );
		mv.visitMaxs( 0, 0 );
		mv.visitEnd();
	}

	private static void emitDescriptor(MethodVisitor mv) {
		mv.visitMethodInsn( INVOKESTATIC, "java/lang/invoke/MethodType", "methodType",
				"(Ljava/lang/Class;[Ljava/lang/Class;)Ljava/lang/invoke/MethodType;", false );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/invoke/MethodType", "toMethodDescriptorString", "()Ljava/lang/String;", false );
	}

	/**
	 * Multi-value (bulk) accessors are not generated at build time yet.
	 * Throwing {@link org.hibernate.accessor.MultiValueAccessorGenerationException} is the contract the accessor
	 * library defines for consumers to fall back to per-property access.
	 * The Quarkus ORM integration wraps this factory and returns {@code null} for bulk accessors without calling
	 * these methods, so normal ORM bootstrap does not use these exceptions for control flow. Direct callers
	 * still receive the exception required by the accessor contract; that contract does not define a nullable result.
	 *
	 * <pre>
	 * public MultiValueReader multiValueReader(Class type, Member... members) {
	 *     throw new MultiValueAccessorGenerationException(
	 *             "Multi-value accessors are not generated at build time by this AOT accessor factory");
	 * }
	 * </pre>
	 *
	 * The writer overload has the same body and returns {@code MultiValueWriter}.
	 */
	private static void generateMultiValueAccessor(ClassWriter cw, String factoryMethodName, String returnInterface) {
		MethodVisitor mv = cw.visitMethod( ACC_PUBLIC | ACC_VARARGS, factoryMethodName,
				"(Ljava/lang/Class;[Ljava/lang/reflect/Member;)L" + returnInterface + ";", null, null );
		mv.visitCode();
		mv.visitTypeInsn( NEW, MULTI_VALUE_GENERATION_EXCEPTION_INTERNAL );
		mv.visitInsn( DUP );
		mv.visitLdcInsn( "Multi-value accessors are not generated at build time by this AOT accessor factory" );
		mv.visitMethodInsn( INVOKESPECIAL, MULTI_VALUE_GENERATION_EXCEPTION_INTERNAL,
				"<init>", "(Ljava/lang/String;)V", false );
		mv.visitInsn( ATHROW );
		mv.visitMaxs( 0, 0 );
		mv.visitEnd();
	}

	// Example generated code (names, types and indexes depend on the registered members):
	// private QuarkusHibernateAccessorFactory(AccessorFactory fallback) {
	//     super();
	//     AotCompatibility.verifyRuntime(QuarkusHibernateAccessorFactory.class, runtimeApiVersion);
	//     this.fallback = fallback;
	// }
	// Without fallback, omit the parameter and field assignment.
	private void generateConstructor(ClassWriter cw, boolean withFallback) {
		String desc = withFallback
				? "(L" + FACTORY_INTERFACE_INTERNAL + ";)V"
				: "()V";
		MethodVisitor mv = cw.visitMethod( ACC_PRIVATE, "<init>", desc, null, null );
		mv.visitCode();
		mv.visitVarInsn( ALOAD, 0 );
		mv.visitMethodInsn( INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false );
		mv.visitLdcInsn( Type.getObjectType( FACTORY_IMPLEMENTATION_INTERNAL ) );
		pushIntConst( mv, GeneratorConstants.RUNTIME_API_VERSION );
		mv.visitMethodInsn( INVOKESTATIC, AOT_COMPATIBILITY_INTERNAL, "verifyRuntime", "(Ljava/lang/Class;I)V", false );
		if ( withFallback ) {
			mv.visitVarInsn( ALOAD, 0 );
			mv.visitVarInsn( ALOAD, 1 );
			mv.visitFieldInsn( PUTFIELD, FACTORY_IMPLEMENTATION_INTERNAL, "fallback",
					"L" + FACTORY_INTERFACE_INTERNAL + ";" );
		}
		mv.visitInsn( RETURN );
		mv.visitMaxs( 0, 0 );
		mv.visitEnd();
	}

	// Example generated code (names, types and indexes depend on the registered members):
	// public static AccessorFactory create(AccessorFactory fallback) {
	//     if (INSTANCE == null) {
	//         synchronized (QuarkusHibernateAccessorFactory.class) {
	//             if (INSTANCE == null) {
	//                 INSTANCE = new QuarkusHibernateAccessorFactory(fallback);
	//             }
	//         }
	//     }
	//     return INSTANCE;
	// }
	// Without fallback, both create() and the constructor take no arguments.
	// The catch-all handler emits the monitor release required when the synchronized block throws.
	//
	// First call wins: INSTANCE is created once, from the fallback passed to whichever call
	// observes it as null. Every later call returns that same instance and silently discards its
	// own fallback argument, which is never compared against the one already captured. There is no
	// reset, so callers that need a particular fallback must install it before anything else can
	// request the factory.
	private void generateCreateMethod(ClassWriter cw, boolean withFallback) {
		String factoryDesc = "L" + FACTORY_INTERFACE_INTERNAL + ";";
		String implDesc = "L" + FACTORY_IMPLEMENTATION_INTERNAL + ";";
		String createDesc = withFallback
				? "(" + factoryDesc + ")" + factoryDesc
				: "()" + factoryDesc;
		String ctorDesc = withFallback
				? "(" + factoryDesc + ")V"
				: "()V";

		MethodVisitor mv = cw.visitMethod( ACC_PUBLIC | ACC_STATIC, "create", createDesc, null, null );
		mv.visitCode();

		// First null check (no lock)
		mv.visitFieldInsn( GETSTATIC, FACTORY_IMPLEMENTATION_INTERNAL, "INSTANCE", factoryDesc );
		Label notNull1 = new Label();
		mv.visitJumpInsn( IFNONNULL, notNull1 );

		// synchronized (QuarkusHibernateAccessorFactory.class)
		mv.visitLdcInsn( Type.getObjectType( FACTORY_IMPLEMENTATION_INTERNAL ) );
		mv.visitInsn( DUP );
		int monitorSlot = withFallback ? 1 : 0;
		mv.visitVarInsn( ASTORE, monitorSlot );
		mv.visitInsn( MONITORENTER );

		Label tryStart = new Label();
		Label tryEnd = new Label();
		Label catchLabel = new Label();
		mv.visitTryCatchBlock( tryStart, tryEnd, catchLabel, null );

		mv.visitLabel( tryStart );

		// Second null check (under lock)
		mv.visitFieldInsn( GETSTATIC, FACTORY_IMPLEMENTATION_INTERNAL, "INSTANCE", factoryDesc );
		Label notNull2 = new Label();
		mv.visitJumpInsn( IFNONNULL, notNull2 );

		// INSTANCE = new QuarkusHibernateAccessorFactory(fallback)
		mv.visitTypeInsn( NEW, FACTORY_IMPLEMENTATION_INTERNAL );
		mv.visitInsn( DUP );
		if ( withFallback ) {
			mv.visitVarInsn( ALOAD, 0 );
		}
		mv.visitMethodInsn( INVOKESPECIAL, FACTORY_IMPLEMENTATION_INTERNAL, "<init>", ctorDesc, false );
		mv.visitFieldInsn( PUTSTATIC, FACTORY_IMPLEMENTATION_INTERNAL, "INSTANCE", factoryDesc );

		mv.visitLabel( notNull2 );
		mv.visitFrame( F_FULL,
				withFallback ? 2 : 1,
				withFallback
						? new Object[] { FACTORY_INTERFACE_INTERNAL, "java/lang/Object" }
						: new Object[] { "java/lang/Object" },
				0, null );
		mv.visitVarInsn( ALOAD, monitorSlot );
		mv.visitInsn( MONITOREXIT );

		mv.visitLabel( tryEnd );
		Label afterSync = new Label();
		mv.visitJumpInsn( GOTO, afterSync );

		// catch-all: monitorexit + rethrow
		mv.visitLabel( catchLabel );
		mv.visitFrame( F_FULL,
				withFallback ? 2 : 1,
				withFallback
						? new Object[] { FACTORY_INTERFACE_INTERNAL, "java/lang/Object" }
						: new Object[] { "java/lang/Object" },
				1, new Object[] { "java/lang/Throwable" } );
		mv.visitVarInsn( ALOAD, monitorSlot );
		mv.visitInsn( MONITOREXIT );
		mv.visitInsn( ATHROW );

		mv.visitLabel( afterSync );
		mv.visitFrame( F_FULL,
				withFallback ? 2 : 1,
				withFallback
						? new Object[] { FACTORY_INTERFACE_INTERNAL, "java/lang/Object" }
						: new Object[] { "java/lang/Object" },
				0, null );

		mv.visitLabel( notNull1 );
		mv.visitFrame( F_FULL,
				withFallback ? 1 : 0,
				withFallback
						? new Object[] { FACTORY_INTERFACE_INTERNAL }
						: new Object[] { },
				0, null );
		mv.visitFieldInsn( GETSTATIC, FACTORY_IMPLEMENTATION_INTERNAL, "INSTANCE", factoryDesc );
		mv.visitInsn( ARETURN );

		mv.visitMaxs( 0, 0 );
		mv.visitEnd();
	}

	// Example generated code (names, types and indexes depend on the registered members):
	// public ValueReader valueReader(Field member) {
	//     String className = member.getDeclaringClass().getName();
	//     String key = memberKey(member);
	//     switch (className) {
	//         case "example.Model": {
	//             if (member.getDeclaringClass() != Model.class) break;
	//             AotCompatibility.verifyDispatch(Model.class, Model.$$__hibernateAccessor_dispatchVersion(Model.class), min, max);
	//             int memberIndex = Model.$$__hibernateAccessor_fieldReaderIndex(key);
	//             if (memberIndex >= 0) return new GeneratedReader(0, memberIndex);
	//             break;
	//         }
	//         // More registered hosts...
	//     }
	//     return fallback.valueReader(member);
	//     // Without fallback: throw new UnsupportedOperationException(className + "." + key);
	// }
	// Method readers and field/method writers use the corresponding host lookup and factory overload.
	private void generateAccessor(ClassWriter cw, boolean withFallback, String factoryMethodName,
			String reflectType, String hostMethodName, String returnInterface, List<String> classNames) {
		String hostMethodDesc = MEMBER_LOOKUP_DESCRIPTOR;

		MethodVisitor mv = cw.visitMethod( ACC_PUBLIC, factoryMethodName,
				"(L" + reflectType + ";)L" + returnInterface + ";", null, null );
		mv.visitCode();

		boolean constructor = METHOD_NAME_INSTANTIATOR_INDEX.equals( hostMethodName );
		if ( !constructor ) {
			// Validate field and method shape before lookup or fallback.
			mv.visitVarInsn( ALOAD, 1 );
			boolean field = reflectType.equals( "java/lang/reflect/Field" );
			mv.visitMethodInsn( INVOKESTATIC, "org/hibernate/accessor/spi/MemberValidation",
					field ? "validateInstanceMember" : factoryMethodName.equals( "valueReader" ) ? "validateReaderMethod" : "validateWriterMethod",
					field ? "(Ljava/lang/reflect/Member;)V" : "(Ljava/lang/reflect/Method;)V", false );
		}

		// slot 0 = this, slot 1 = reflected member
		// Extract className -> slot 2
		mv.visitVarInsn( ALOAD, 1 );
		mv.visitMethodInsn( INVOKEVIRTUAL, reflectType, "getDeclaringClass",
				"()Ljava/lang/Class;", false );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/Class", "getName",
				"()Ljava/lang/String;", false );
		mv.visitVarInsn( ASTORE, 2 );

		// Extract member key -> slot 3
		mv.visitVarInsn( ALOAD, 1 );
		if ( constructor ) {
			mv.visitMethodInsn( INVOKESTATIC, FACTORY_IMPLEMENTATION_INTERNAL, "constructorDescriptor",
					"(Ljava/lang/reflect/Constructor;)Ljava/lang/String;", false );
		}
		else {
			mv.visitMethodInsn( INVOKESTATIC, FACTORY_IMPLEMENTATION_INTERNAL, "memberKey",
					"(Ljava/lang/reflect/Member;)Ljava/lang/String;", false );
		}
		mv.visitVarInsn( ASTORE, 3 );

		if ( classNames.isEmpty() ) {
			emitThrowOrFallback( mv, withFallback, factoryMethodName, reflectType, returnInterface );
			mv.visitMaxs( 0, 0 );
			mv.visitEnd();
			return;
		}

		Label throwLabel = new Label();

		if ( classNames.size() <= stringChunkSize ) {
			generateValueAccessorSwitch( mv, classNames, hostMethodName, hostMethodDesc, throwLabel );
		}
		else {
			generateValueAccessorChunked( cw, mv, factoryMethodName + "_" + hostMethodName,
					classNames, hostMethodName, hostMethodDesc, returnInterface, throwLabel );
		}

		// After switch — no class match or null result
		mv.visitLabel( throwLabel );
		mv.visitFrame( F_FULL, 4,
				new Object[] {
						FACTORY_IMPLEMENTATION_INTERNAL,
						reflectType,
						"java/lang/String",
						"java/lang/String" },
				0, null );
		emitThrowOrFallback( mv, withFallback, factoryMethodName, reflectType, returnInterface );

		mv.visitMaxs( 0, 0 );
		mv.visitEnd();
	}

	/** Consumes a member index and leaves an accessor or null for fallback handling. */
	private void emitAccessorConstruction(MethodVisitor mv, int classIndex, String method, int reflectedMemberSlot) {
		String implementation = switch ( method ) {
			case METHOD_NAME_INSTANTIATOR_INDEX -> names.instantiator();
			case METHOD_NAME_FIELD_READER_INDEX, METHOD_NAME_METHOD_READER_INDEX -> names.reader();
			default -> names.writer();
		};
		implementation = implementation.replace( '.', '/' );
		Label missing = new Label();
		Label done = new Label();
		mv.visitInsn( DUP );
		mv.visitJumpInsn( IFLT, missing );
		mv.visitTypeInsn( NEW, implementation );
		mv.visitInsn( DUP );
		// Move both uninitialized references below the member index.
		mv.visitInsn( DUP2_X1 );
		mv.visitInsn( POP2 );
		pushIntConst( mv, classIndex );
		mv.visitInsn( SWAP );
		String constructorDescriptor = "(II)V";
		if ( METHOD_NAME_INSTANTIATOR_INDEX.equals( method ) ) {
			mv.visitVarInsn( ALOAD, reflectedMemberSlot );
			mv.visitTypeInsn( CHECKCAST, "java/lang/reflect/Constructor" );
			mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/reflect/Constructor", "getParameterCount", "()I", false );
			constructorDescriptor = "(III)V";
		}
		mv.visitMethodInsn( INVOKESPECIAL, implementation, "<init>", constructorDescriptor, false );
		if ( METHOD_NAME_INSTANTIATOR_INDEX.equals( method ) ) {
			mv.visitVarInsn( ALOAD, reflectedMemberSlot );
			mv.visitTypeInsn( CHECKCAST, "java/lang/reflect/Constructor" );
			mv.visitMethodInsn( INVOKESTATIC, "org/hibernate/accessor/spi/MemberValidation", "validateInstantiator",
					"(L" + INSTANTIATOR_INTERFACE_INTERNAL + ";Ljava/lang/reflect/Constructor;)L" + INSTANTIATOR_INTERFACE_INTERNAL + ";", false );
		}
		mv.visitJumpInsn( GOTO, done );
		mv.visitLabel( missing );
		mv.visitInsn( POP );
		mv.visitInsn( ACONST_NULL );
		mv.visitLabel( done );
	}


	// The switch in generateAccessor uses locals className (slot 2) and key (slot 3).
	private void generateValueAccessorSwitch(MethodVisitor mv, List<String> classNames,
			String hostMethodName, String hostMethodDesc, Label throwLabel) {
		Label defaultLabel = new Label();

		emitStringSwitch( mv, 2, 4, classNames, defaultLabel, (caseMv, classIdx) -> {
			int index = classIndexes.get( classNames.get( classIdx ) );
			DispatchTarget target = targets.get( index );

			emitDispatchCheck( caseMv, target, 1, throwLabel );

			caseMv.visitVarInsn( ALOAD, 3 );
			caseMv.visitMethodInsn( INVOKESTATIC, target.internalOwner(), hostMethodName,
					hostMethodDesc, target.interfaceOwner() );
			emitAccessorConstruction( caseMv, index, hostMethodName, 1 );
			caseMv.visitInsn( DUP );
			Label notNull = new Label();
			caseMv.visitJumpInsn( IFNONNULL, notNull );
			caseMv.visitInsn( POP );
			caseMv.visitJumpInsn( GOTO, throwLabel );
			caseMv.visitLabel( notNull );
			caseMv.visitInsn( ARETURN );
		} );

		// Default of string switch — no class match
		mv.visitLabel( defaultLabel );
		mv.visitFrame( F_SAME, 0, null, 0, null );
		mv.visitJumpInsn( GOTO, throwLabel );
	}

	// Generated dispatch shape; lookup is a placeholder helper name and numChunks is a build-time constant:
	// ValueReader result;
	// switch ((className.hashCode() & 0x7FFFFFFF) % numChunks) {
	//     case 0: result = lookup$0(className, key, member); break;
	//     case 1: result = lookup$1(className, key, member); break;
	//     default: /* jump to throw/fallback block */
	// }
	// if (result != null) return result;
	// Otherwise jump to the caller's throw/fallback block; empty buckets do so directly.
	private void generateValueAccessorChunked(ClassWriter cw, MethodVisitor mv,
			String chunkBaseName,
			List<String> classNames, String hostMethodName, String hostMethodDesc,
			String implInternal, Label throwLabel) {
		int numChunks = ( classNames.size() - 1 ) / stringChunkSize + 1;

		List<List<String>> chunks = new ArrayList<>();
		for ( int i = 0; i < numChunks; i++ ) {
			chunks.add( new ArrayList<>() );
		}
		// Use the same hash partition in the generated dispatcher so each request visits only one bucket.
		// Equality checks in bounded helpers still distinguish names with identical hashes.
		for ( String className : classNames ) {
			int bucket = ( className.hashCode() & 0x7FFFFFFF ) % numChunks;
			chunks.get( bucket ).add( className );
		}

		String chunkMethodDesc = "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/reflect/Member;)" + "L" + implInternal + ";";

		for ( int i = 0; i < numChunks; i++ ) {
			if ( !chunks.get( i ).isEmpty() ) {
				generateValueAccessorChunkMethod( cw, chunkBaseName + "$" + i,
						chunkMethodDesc, chunks.get( i ), hostMethodName, hostMethodDesc
				);
			}
		}

		// Dispatcher in the main method
		Label defaultLabel = new Label();
		Label[] labels = new Label[numChunks];
		for ( int i = 0; i < numChunks; i++ ) {
			labels[i] = chunks.get( i ).isEmpty() ? defaultLabel : new Label();
		}

		mv.visitVarInsn( ALOAD, 2 );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/String", "hashCode", "()I", false );
		mv.visitLdcInsn( 0x7FFFFFFF );
		mv.visitInsn( IAND );
		pushIntConst( mv, numChunks );
		mv.visitInsn( IREM );
		mv.visitTableSwitchInsn( 0, numChunks - 1, defaultLabel, labels );

		for ( int i = 0; i < numChunks; i++ ) {
			if ( !chunks.get( i ).isEmpty() ) {
				mv.visitLabel( labels[i] );
				mv.visitFrame( F_SAME, 0, null, 0, null );
				mv.visitVarInsn( ALOAD, 2 );
				mv.visitVarInsn( ALOAD, 3 );
				mv.visitVarInsn( ALOAD, 1 );
				mv.visitMethodInsn( INVOKESTATIC, FACTORY_IMPLEMENTATION_INTERNAL, chunkBaseName + "$" + i,
						chunkMethodDesc, false );
				// Check for null result
				mv.visitInsn( DUP );
				Label notNull = new Label();
				mv.visitJumpInsn( IFNONNULL, notNull );
				mv.visitInsn( POP );
				mv.visitJumpInsn( GOTO, throwLabel );
				mv.visitLabel( notNull );
				mv.visitInsn( ARETURN );
			}
		}

		mv.visitLabel( defaultLabel );
		mv.visitFrame( F_SAME, 0, null, 0, null );
		mv.visitJumpInsn( GOTO, throwLabel );
	}

	// Example generated chunk helper (lookup stands for the supplied methodName):
	// private static ValueReader lookup$0(String className, String key, Member member) {
	//     switch (className) {
	//         case "example.Model":
	//             if (member.getDeclaringClass() != Model.class) return null;
	//             int memberIndex = Model.$$__hibernateAccessor_fieldReaderIndex(key);
	//             return memberIndex >= 0 ? new GeneratedReader(0, memberIndex) : null;
	//         default: return null;
	//     }
	// }
	private void generateValueAccessorChunkMethod(ClassWriter cw, String methodName,
			String methodDesc, List<String> classNames, String hostMethodName, String hostMethodDesc) {
		// A hash bucket may contain every registered class. Bound each generated method by count.
		for ( int start = 0, part = 0; start < classNames.size(); start += stringChunkSize, part++ ) {
			int end = Math.min( start + stringChunkSize, classNames.size() );
			String current = part == 0 ? methodName : methodName + "$part" + part;
			String next = end == classNames.size() ? null : methodName + "$part" + ( part + 1 );
			generateValueAccessorChunkPart( cw, current, methodDesc, classNames.subList( start, end ),
					hostMethodName, hostMethodDesc, next );
		}
	}

	private void generateValueAccessorChunkPart(ClassWriter cw, String methodName,
			String methodDesc, List<String> classNames,
			String hostMethodName, String hostMethodDesc, String next) {
		MethodVisitor mv = cw.visitMethod( ACC_PRIVATE | ACC_STATIC, methodName,
				methodDesc, null, null );
		mv.visitCode();

		Label defaultLabel = new Label();

		// slot 0 = className, slot 1 = memberName, slot 2 = reflected member
		Label mismatch = new Label();
		emitStringSwitch( mv, 0, 3, classNames, defaultLabel, (caseMv, classIdx) -> {
			int index = classIndexes.get( classNames.get( classIdx ) );
			DispatchTarget target = targets.get( index );

			emitDispatchCheck( caseMv, target, 2, mismatch );

			caseMv.visitVarInsn( ALOAD, 1 );
			caseMv.visitMethodInsn( INVOKESTATIC, target.internalOwner(), hostMethodName,
					hostMethodDesc, target.interfaceOwner() );
			emitAccessorConstruction( caseMv, index, hostMethodName, 2 );
			caseMv.visitInsn( ARETURN );
		} );

		mv.visitLabel( defaultLabel );
		mv.visitFrame( F_SAME, 0, null, 0, null );
		if ( next != null ) {
			mv.visitVarInsn( ALOAD, 0 );
			mv.visitVarInsn( ALOAD, 1 );
			mv.visitVarInsn( ALOAD, 2 );
			mv.visitMethodInsn( INVOKESTATIC, FACTORY_IMPLEMENTATION_INTERNAL, next, methodDesc, false );
		}
		else {
			mv.visitInsn( ACONST_NULL );
		}
		mv.visitInsn( ARETURN );
		mv.visitLabel( mismatch );
		mv.visitInsn( ACONST_NULL );
		mv.visitInsn( ARETURN );

		mv.visitMaxs( 0, 0 );
		mv.visitEnd();
	}

	private static void emitDispatchCheck(MethodVisitor mv, DispatchTarget target, int memberSlot, Label mismatch) {
		mv.visitVarInsn( ALOAD, memberSlot );
		mv.visitMethodInsn( INVOKEINTERFACE, "java/lang/reflect/Member", "getDeclaringClass", "()Ljava/lang/Class;", true );
		mv.visitInsn( DUP );
		if ( target.publicDeclaringClass() ) {
			mv.visitLdcInsn( Type.getObjectType( GenerationUtil.fqcnToName( target.declaringClass() ) ) );
		}
		else {
			mv.visitMethodInsn( INVOKESTATIC, target.internalOwner(), METHOD_NAME_HOST_CLASS, "()Ljava/lang/Class;", false );
		}
		// A foreign class with the same name is a normal miss. Only probe a matching target.
		Label match = new Label();
		mv.visitJumpInsn( IF_ACMPEQ, match );
		mv.visitInsn( POP );
		mv.visitJumpInsn( GOTO, mismatch );
		mv.visitLabel( match );
		mv.visitInsn( DUP );
		mv.visitMethodInsn( INVOKESTATIC, target.internalOwner(), GeneratorConstants.METHOD_NAME_DISPATCH_VERSION,
				GeneratorConstants.DISPATCH_VERSION_DESCRIPTOR, target.interfaceOwner() );
		pushIntConst( mv, GeneratorConstants.MIN_DISPATCH_VERSION );
		pushIntConst( mv, GeneratorConstants.MAX_DISPATCH_VERSION );
		mv.visitMethodInsn( INVOKESTATIC, AOT_COMPATIBILITY_INTERNAL, "verifyDispatch", "(Ljava/lang/Class;III)V", false );
	}

	// Example generated terminal block; the factory method and member type vary by accessor kind:
	// return this.fallback.valueReader(member);
	// Or, without fallback:
	// throw new UnsupportedOperationException(className + "." + key);
	private void emitThrowOrFallback(MethodVisitor mv, boolean withFallback, String factoryMethodName,
			String reflectType, String returnInterface) {
		if ( withFallback ) {
			mv.visitVarInsn( ALOAD, 0 );
			mv.visitFieldInsn( GETFIELD, FACTORY_IMPLEMENTATION_INTERNAL, "fallback", "L" + FACTORY_INTERFACE_INTERNAL + ";" );
			mv.visitVarInsn( ALOAD, 1 );
			mv.visitMethodInsn( INVOKEINTERFACE, FACTORY_INTERFACE_INTERNAL, factoryMethodName,
					"(L" + reflectType + ";)L" + returnInterface + ";", true );
			mv.visitInsn( ARETURN );
		}
		else {
			emitThrow( mv );
		}
	}

	// Generated failure expression; className and key are locals in slots 2 and 3:
	// throw new UnsupportedOperationException(className + "." + key);
	private static void emitThrow(MethodVisitor mv) {
		mv.visitTypeInsn( NEW, "java/lang/UnsupportedOperationException" );
		mv.visitInsn( DUP );
		mv.visitVarInsn( ALOAD, 2 );
		mv.visitLdcInsn( "." );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/String", "concat",
				"(Ljava/lang/String;)Ljava/lang/String;", false );
		mv.visitVarInsn( ALOAD, 3 );
		mv.visitMethodInsn( INVOKEVIRTUAL, "java/lang/String", "concat",
				"(Ljava/lang/String;)Ljava/lang/String;", false );
		mv.visitMethodInsn( INVOKESPECIAL, "java/lang/UnsupportedOperationException",
				"<init>", "(Ljava/lang/String;)V", false );
		mv.visitInsn( ATHROW );
	}
}
