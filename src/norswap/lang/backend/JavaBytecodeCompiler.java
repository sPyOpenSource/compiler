package norswap.lang.backend;

import norswap.utils.visitors.ValuedVisitor;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import static org.objectweb.asm.Opcodes.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;

import static norswap.lang.backend.AsmUtils.*;

import norswap.lang.java.ast.*;
import norswap.lang.java.ast.expr.*;

public class JavaBytecodeCompiler
{
    private final ValuedVisitor<Object, Object> visitor = new ValuedVisitor<>();

    public JavaBytecodeCompiler() {
        // expressions
        visitor.register(Literal.class,              this::literal);
        visitor.register(BinaryExpression.class,     this::binaryExpression);
        visitor.register(UnaryExpression.class,      this::unaryExpression);
        visitor.register(Identifier.class,           this::identifier);
        visitor.register(MethodCall.class,           this::methodCall);
        visitor.register(Constructor.class,          this::constructor);
        visitor.register(ArrayAccess.class,          this::arrayAccess);
        visitor.register(ArrayConstructorCall.class, this::arrayConstructorCall);
        visitor.register(ParenExpression.class,      this::parenExpression);
        visitor.register(DotIden.class,              this::dotIden);
        visitor.register(This.class,                 this::thisExpr);

        // statements / declarations
        visitor.register(JavaFile.class,             this::javaFile);
        visitor.register(TypeDeclaration.class,      this::typeDeclaration);
        visitor.register(Block.class,                this::block);
        visitor.register(StVar.class,                this::stVar);
        visitor.register(MethodDeclaration.class,    this::methodDeclaration);
        visitor.register(ConstructorDeclaration.class, this::constructorDeclaration);
        visitor.register(StIf.class,                 this::stIf);
        visitor.register(StWhile.class,              this::stWhile);
        visitor.register(StFor.class,                this::stFor);
        visitor.register(StReturn.class,             this::stReturn);
    }

    private String containerName;
    private ClassWriter container;
    private MethodVisitor method;
    private int variableCounter;
    private HashMap<String, Integer> variables = new HashMap<>();
    private boolean isStaticMethod;
    private boolean isClassMember;

    public static org.objectweb.asm.Type asmType(TType type) {
        if (type instanceof PrimitiveType) {
            PrimitiveType p = (PrimitiveType) type;
            switch (p.name()) {
                case _int:     return org.objectweb.asm.Type.INT_TYPE;
                case _long:    return org.objectweb.asm.Type.LONG_TYPE;
                case _float:   return org.objectweb.asm.Type.FLOAT_TYPE;
                case _double:  return org.objectweb.asm.Type.DOUBLE_TYPE;
                case _boolean: return org.objectweb.asm.Type.BOOLEAN_TYPE;
                case _char:    return org.objectweb.asm.Type.CHAR_TYPE;
                case _byte:    return org.objectweb.asm.Type.BYTE_TYPE;
                case _short:   return org.objectweb.asm.Type.SHORT_TYPE;
                case _void:    return org.objectweb.asm.Type.VOID_TYPE;
                default: throw new Error("unreachable");
            }
        } else if (type instanceof ClassType) {
            ClassType c = (ClassType) type;
            String internalName = c.parts().stream()
                .map(p -> p.name().name())
                .collect(Collectors.joining("/"));
            return org.objectweb.asm.Type.getObjectType(internalName);
        } else if (type instanceof ArrayType) {
            ArrayType a = (ArrayType) type;
            String desc = "[" + fieldDescriptor(a.stem());
            return org.objectweb.asm.Type.getType(desc);
        }
        throw new UnsupportedOperationException("unknown type: " + type);
    }

    public static String fieldDescriptor(TType type) {
        return asmType(type).getDescriptor();
    }

    public static String methodDescriptor(TType returnType, List<TType> paramTypes) {
        StringBuilder b = new StringBuilder("(");
        for (TType t : paramTypes)
            b.append(fieldDescriptor(t));
        b.append(")");
        b.append(fieldDescriptor(returnType));
        return b.toString();
    }

    public CompilationResult compile(JavaFile file) {
        container = null;
        containerName = null;
        run(file);
        byte[] bytecode = container.toByteArray();
        GeneratedClass mainClass = new GeneratedClass(containerName, bytecode);
        return new CompilationResult(mainClass, List.of());
    }

    private Object run(Object node) {
        return visitor.apply(node);
    }

    // region expression stubs

    private Object literal(Literal node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object binaryExpression(BinaryExpression node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object unaryExpression(UnaryExpression node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object identifier(Identifier node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object methodCall(MethodCall node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object constructor(Constructor node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object arrayAccess(ArrayAccess node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object arrayConstructorCall(ArrayConstructorCall node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object parenExpression(ParenExpression node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object dotIden(DotIden node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object thisExpr(This node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    // endregion

    // region statement / declaration stubs

    private Object javaFile(JavaFile node) {
        for (TypeDeclaration decl : node.type_declarations()) {
            run(decl);
        }
        return null;
    }

    private Object typeDeclaration(TypeDeclaration node) {
        String internalName = node.name().name();
        this.containerName = internalName;

        container = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        container.visit(V1_8, ACC_PUBLIC, containerName, null, "java/lang/Object", null);

        isClassMember = true;
        boolean hasConstructor = false;

        for (Declaration decl : node.declarations()) {
            if (decl instanceof ConstructorDeclaration)
                hasConstructor = true;
            run(decl);
        }

        isClassMember = false;

        if (!hasConstructor) {
            MethodVisitor init = container.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(ALOAD, 0);
            init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(RETURN);
            init.visitMaxs(-1, -1);
            init.visitEnd();
        }

        container.visitEnd();
        return null;
    }

    private Object block(Block node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object stVar(StVar node) {
        if (!isClassMember)
            return null;

        for (VarDeclarator declarator : node.declarators()) {
            int access = ACC_PUBLIC;

            for (Modifier mod : node.modifiers()) {
                if (mod instanceof Keyword kw) {
                    switch (kw) {
                        case _public    -> access = ACC_PUBLIC;
                        case _private   -> access = ACC_PRIVATE;
                        case _protected -> access = ACC_PROTECTED;
                        case _static    -> access |= ACC_STATIC;
                        case _final     -> access |= ACC_FINAL;
                    }
                }
            }

            String name = declarator.id().name().name();
            String desc = fieldDescriptor(node.type());
            container.visitField(access, name, desc, null, null).visitEnd();
        }
        return null;
    }

    private Object methodDeclaration(MethodDeclaration node) {
        return null;
    }

    private Object constructorDeclaration(ConstructorDeclaration node) {
        return null;
    }

    private Object stIf(StIf node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object stWhile(StWhile node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object stFor(StFor node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object stReturn(StReturn node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    // endregion
}
