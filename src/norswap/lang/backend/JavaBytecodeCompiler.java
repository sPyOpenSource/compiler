package norswap.lang.backend;

import norswap.utils.data.wrappers.Pair;
import norswap.utils.visitors.ValuedVisitor;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import static org.objectweb.asm.Opcodes.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;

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
    /** Maps variable names to (slot index, ASM type). */
    private HashMap<String, Pair<Integer, Type>> variables = new HashMap<>();
    private boolean isStaticMethod;
    private boolean isClassMember;
    private final HashMap<String, String> fieldDescriptors = new HashMap<>();
    private List<Declaration> classDeclarations;

    private static String resolveSimpleName(String name) {
        return switch (name) {
            case "String" -> "java/lang/String";
            case "Object" -> "java/lang/Object";
            case "Class"  -> "java/lang/Class";
            case "Throwable" -> "java/lang/Throwable";
            case "Exception" -> "java/lang/Exception";
            case "RuntimeException" -> "java/lang/RuntimeException";
            case "System" -> "java/lang/System";
            case "Boolean" -> "java/lang/Boolean";
            case "Byte"    -> "java/lang/Byte";
            case "Short"   -> "java/lang/Short";
            case "Integer" -> "java/lang/Integer";
            case "Long"    -> "java/lang/Long";
            case "Float"   -> "java/lang/Float";
            case "Double"  -> "java/lang/Double";
            case "Character" -> "java/lang/Character";
            case "Void"    -> "java/lang/Void";
            case "Math"    -> "java/lang/Math";
            case "StringBuilder" -> "java/lang/StringBuilder";
            case "StringBuffer" -> "java/lang/StringBuffer";
            case "Comparable" -> "java/lang/Comparable";
            case "Iterable" -> "java/lang/Iterable";
            case "Runnable" -> "java/lang/Runnable";
            case "Thread"  -> "java/lang/Thread";
            case "Override" -> "java/lang/Override";
            case "SuppressWarnings" -> "java/lang/SuppressWarnings";
            case "Deprecated" -> "java/lang/Deprecated";
            case "FunctionalInterface" -> "java/lang/FunctionalInterface";
            case "AutoCloseable" -> "java/lang/AutoCloseable";
            case "Cloneable" -> "java/lang/Cloneable";
            case "Serializable" -> "java/io/Serializable";
            default -> name;
        };
    }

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
                .map(p -> resolveSimpleName(p.name().name()))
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
        Object value = node.value();
        if (value instanceof String s) {
            method.visitLdcInsn(s);
        } else if (value instanceof Integer i) {
            AsmUtils.loadConstant(method, i);
        } else if (value instanceof Long l) {
            AsmUtils.loadConstant(method, l);
        } else if (value instanceof Float f) {
            AsmUtils.loadConstant(method, f);
        } else if (value instanceof Double d) {
            AsmUtils.loadConstant(method, d);
        } else if (value instanceof Boolean b) {
            method.visitInsn(b ? ICONST_1 : ICONST_0);
        } else if (value instanceof Character c) {
            AsmUtils.loadConstant(method, (int) c);
        } else if (value == null) {
            method.visitInsn(ACONST_NULL);
        } else {
            throw new UnsupportedOperationException("literal: " + value);
        }
        return null;
    }

    private Object binaryExpression(BinaryExpression node) {
        if (node.operator() == BinaryOperator.ASSIGNMENT) {
            if (node.left() instanceof Identifier id) {
                run(node.right());
                Pair<Integer, Type> info = variables.get(id.name());
                if (info != null) {
                    method.visitVarInsn(info.b.getOpcode(ISTORE), info.a);
                }
                return null;
            }
            if (node.left() instanceof DotIden dot) {
                run(dot.operand());
                run(node.right());
                String fieldName = dot.id().name();
                String desc = fieldDescriptors.get(fieldName);
                if (desc != null) {
                    method.visitFieldInsn(PUTFIELD, containerName, fieldName, desc);
                    return null;
                }
                throw new UnsupportedOperationException("unknown field: " + fieldName);
            }
            throw new UnsupportedOperationException("complex assignment LHS");
        }

        if (node.operator() == BinaryOperator.CONDITIONAL_AND
            || node.operator() == BinaryOperator.CONDITIONAL_OR) {
            int opcode = node.operator() == BinaryOperator.CONDITIONAL_AND ? IFEQ : IFNE;
            Label endLabel = new Label();
            run(node.left());
            method.visitInsn(DUP);
            method.visitJumpInsn(opcode, endLabel);
            method.visitInsn(POP);
            run(node.right());
            method.visitLabel(endLabel);
            return null;
        }

        run(node.left());
        run(node.right());

        switch (node.operator()) {
            case EQUAL_TO, NOT_EQUAL_TO, LESS_THAN, GREATER_THAN,
                 LESS_THAN_EQUAL, GREATER_THAN_EQUAL -> {
                Label trueLabel = new Label();
                Label endLabel = new Label();
                int ifOp = switch (node.operator()) {
                    case EQUAL_TO -> IF_ICMPEQ;
                    case NOT_EQUAL_TO -> IF_ICMPNE;
                    case LESS_THAN -> IF_ICMPLT;
                    case GREATER_THAN -> IF_ICMPGT;
                    case LESS_THAN_EQUAL -> IF_ICMPLE;
                    case GREATER_THAN_EQUAL -> IF_ICMPGE;
                    default -> throw new AssertionError();
                };
                method.visitJumpInsn(ifOp, trueLabel);
                method.visitInsn(ICONST_0);
                method.visitJumpInsn(GOTO, endLabel);
                method.visitLabel(trueLabel);
                method.visitInsn(ICONST_1);
                method.visitLabel(endLabel);
                return null;
            }

            case ADD, SUBTRACT, MULTIPLY, DIVIDE, REMAINDER -> {
                int opcode = switch (node.operator()) {
                    case ADD -> IADD;
                    case SUBTRACT -> ISUB;
                    case MULTIPLY -> IMUL;
                    case DIVIDE -> IDIV;
                    case REMAINDER -> IREM;
                    default -> throw new AssertionError();
                };
                method.visitInsn(opcode);
                return null;
            }

            default -> throw new UnsupportedOperationException("op: " + node.operator());
        }
    }

    private Object unaryExpression(UnaryExpression node) {
        switch (node.operator()) {
            case LOGICAL_COMPLEMENT -> {
                run(node.operand());
                Label falseLabel = new Label();
                Label endLabel = new Label();
                method.visitJumpInsn(IFEQ, falseLabel);
                method.visitInsn(ICONST_0);
                method.visitJumpInsn(GOTO, endLabel);
                method.visitLabel(falseLabel);
                method.visitInsn(ICONST_1);
                method.visitLabel(endLabel);
                return null;
            }
            case UNARY_MINUS -> {
                run(node.operand());
                method.visitInsn(INEG);
                return null;
            }
            default ->
                throw new UnsupportedOperationException("unary op: " + node.operator());
        }
    }

    private Object identifier(Identifier node) {
        Pair<Integer, Type> info = variables.get(node.name());
        if (info != null) {
            method.visitVarInsn(info.b.getOpcode(ILOAD), info.a);
        }
        return null;
    }

    private String inferDescriptor(Expression expr) {
        if (expr instanceof Literal lit) {
            Object val = lit.value();
            if (val instanceof Boolean) return "Z";
            if (val instanceof Integer || val instanceof Byte || val instanceof Short || val instanceof Character) return "I";
            if (val instanceof Long) return "J";
            if (val instanceof Float) return "F";
            if (val instanceof Double) return "D";
            if (val instanceof String) return "Ljava/lang/String;";
        }
        if (expr instanceof Identifier id) {
            Pair<Integer, Type> info = variables.get(id.name());
            if (info != null) return info.b.getDescriptor();
        }
        if (expr instanceof ParenExpression paren) {
            return inferDescriptor(paren.expression());
        }
        if (expr instanceof UnaryExpression ue) {
            if (ue.operator() == UnaryOperator.LOGICAL_COMPLEMENT)
                return "Z";
            return inferDescriptor(ue.operand());
        }
        if (expr instanceof DotIden dot) {
            String desc = fieldDescriptors.get(dot.id().name());
            if (desc != null) return desc;
        }
        if (expr instanceof Constructor ctor) {
            return asmType(ctor.type()).getDescriptor();
        }
        if (expr instanceof This) {
            return containerName != null ? "L" + containerName + ";" : "Ljava/lang/Object;";
        }
        if (expr instanceof BinaryExpression be) {
            switch (be.operator()) {
                case EQUAL_TO, NOT_EQUAL_TO, LESS_THAN, GREATER_THAN,
                     LESS_THAN_EQUAL, GREATER_THAN_EQUAL,
                     CONDITIONAL_AND, CONDITIONAL_OR -> {
                    return "Z";
                }
                default -> {
                    String leftDesc = inferDescriptor(be.left());
                    String rightDesc = inferDescriptor(be.right());
                    if ("J".equals(leftDesc) || "J".equals(rightDesc)) return "J";
                    if ("D".equals(leftDesc) || "D".equals(rightDesc)) return "D";
                    if ("F".equals(leftDesc) || "F".equals(rightDesc)) return "F";
                    return "I";
                }
            }
        }
        return "Ljava/lang/String;";
    }

    private Object methodCall(MethodCall node) {
        if (node.receiver() instanceof DotIden dot
            && dot.id().name().equals("out")
            && dot.operand() instanceof Identifier id
            && id.name().equals("System")
            && node.name().name().equals("println")) {

            method.visitFieldInsn(GETSTATIC, "java/lang/System", "out", "Ljava/io/PrintStream;");

            for (Expression arg : node.args()) {
                run(arg);
            }

            String printlnDesc;
            if (node.args().size() == 1) {
                printlnDesc = "(" + inferDescriptor(node.args().get(0)) + ")V";
            } else {
                printlnDesc = "(Ljava/lang/String;)V";
            }
            method.visitMethodInsn(INVOKEVIRTUAL, "java/io/PrintStream", "println", printlnDesc, false);
            return null;
        }

        throw new UnsupportedOperationException("only System.out.println supported for now");
    }

    private Object constructor(Constructor node) {
        String internalName = asmType(node.type()).getInternalName();
        method.visitTypeInsn(NEW, internalName);
        method.visitInsn(DUP);
        for (Expression arg : node.args()) {
            run(arg);
        }
        String paramDesc = node.args().stream()
            .map(this::inferDescriptor)
            .collect(Collectors.joining("", "(", ")V"));
        method.visitMethodInsn(INVOKESPECIAL, internalName, "<init>", paramDesc, false);
        return null;
    }

    private Object arrayAccess(ArrayAccess node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object arrayConstructorCall(ArrayConstructorCall node) {
        throw new UnsupportedOperationException("not yet implemented");
    }

    private Object parenExpression(ParenExpression node) {
        return run(node.expression());
    }

    private Object dotIden(DotIden node) {
        run(node.operand());
        String fieldName = node.id().name();
        String desc = fieldDescriptors.get(fieldName);
        if (desc != null) {
            method.visitFieldInsn(GETFIELD, containerName, fieldName, desc);
            return null;
        }
        throw new UnsupportedOperationException("unknown field: " + fieldName);
    }

    private Object thisExpr(This node) {
        method.visitVarInsn(ALOAD, 0);
        return null;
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
        fieldDescriptors.clear();

        container = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        container.visit(V1_5, ACC_PUBLIC, containerName, null, "java/lang/Object", null);

        isClassMember = true;
        boolean hasConstructor = false;
        classDeclarations = node.declarations();

        for (Declaration decl : node.declarations()) {
            if (decl instanceof ConstructorDeclaration)
                hasConstructor = true;
            run(decl);
        }

        isClassMember = false;

        if (!hasConstructor) {
            method = container.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            method.visitCode();
            method.visitVarInsn(ALOAD, 0);
            method.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);

            for (Declaration d : node.declarations()) {
                if (d instanceof StVar stVar && !stVar.modifiers().stream()
                        .anyMatch(m -> m instanceof Keyword kw && kw == Keyword._static)) {
                    for (VarDeclarator vd : stVar.declarators()) {
                        if (vd.initializer() != null) {
                            method.visitVarInsn(ALOAD, 0);
                            run(vd.initializer());
                            String fn = vd.id().name().name();
                            method.visitFieldInsn(PUTFIELD, internalName, fn, fieldDescriptor(stVar.type()));
                        }
                    }
                }
            }

            method.visitInsn(RETURN);
            method.visitMaxs(-1, -1);
            method.visitEnd();
            method = null;
        }

        container.visitEnd();
        return null;
    }

    private Object block(Block node) {
        for (Statement stmt : node.statements()) {
            run(stmt);
            if (stmt instanceof Constructor) {
                method.visitInsn(POP);
            } else if (stmt instanceof BinaryExpression be) {
                if (be.operator() != BinaryOperator.ASSIGNMENT) {
                    method.visitInsn(POP);
                }
            }
        }
        return null;
    }

    private Object stVar(StVar node) {
        if (isClassMember) {
            for (VarDeclarator declarator : node.declarators()) {
                int access = 0;

                for (Modifier mod : node.modifiers()) {
                    if (mod instanceof Keyword kw) {
                        switch (kw) {
                            case _public    -> access |= ACC_PUBLIC;
                            case _private   -> access |= ACC_PRIVATE;
                            case _protected -> access |= ACC_PROTECTED;
                            case _static    -> access |= ACC_STATIC;
                            case _final     -> access |= ACC_FINAL;
                        }
                    }
                }

                String name = declarator.id().name().name();
                String desc = fieldDescriptor(node.type());
                fieldDescriptors.put(name, desc);
                container.visitField(access, name, desc, null, null).visitEnd();
            }
            return null;
        }

        for (VarDeclarator declarator : node.declarators()) {
            String name = declarator.id().name().name();
            Type asmType = asmType(node.type());
            int index = variableCounter;
            variableCounter += asmType.getSize();
            variables.put(name, new Pair<>(index, asmType));

            if (declarator.initializer() != null) {
                run(declarator.initializer());
                method.visitVarInsn(asmType.getOpcode(ISTORE), index);
            }
        }
        return null;
    }

    private Object methodDeclaration(MethodDeclaration node) {
        String name = node.name().name();
        boolean isStatic = node.modifiers().stream()
            .anyMatch(m -> m instanceof Keyword kw && kw == Keyword._static);
        this.isStaticMethod = isStatic;

        int savedVarCounter = variableCounter;
        variableCounter = 0;
        variables.clear();

        List<TType> paramTypes = new ArrayList<>();
        if (node.parameters() instanceof FormalParameters fp) {
            for (FormalParameter p : fp.parameters()) {
                if (p instanceof IdenParameter ip) {
                    paramTypes.add(ip.type());
                }
            }
        }

        TType returnType = node.return_type() != null
            ? node.return_type()
            : new PrimitiveType(List.of(), BasicType._void);

        String descriptor = methodDescriptor(returnType, paramTypes);
        int access = ACC_PUBLIC | (isStatic ? ACC_STATIC : 0);
        method = container.visitMethod(access, name, descriptor, null, null);
        method.visitCode();

        int slot = isStatic ? 0 : 1;
        if (node.parameters() instanceof FormalParameters fp) {
            for (FormalParameter p : fp.parameters()) {
                if (p instanceof IdenParameter ip) {
                    Type asmType = asmType(ip.type());
                    variables.put(ip.name().name(), new Pair<>(slot, asmType));
                    slot += asmType.getSize();
                }
            }
        }
        variableCounter = slot;

        boolean savedClassMember = isClassMember;
        isClassMember = false;

        if (node.body() != null) {
            run(node.body());
        }

        isClassMember = savedClassMember;

        String retDesc = descriptor.substring(descriptor.indexOf(')') + 1);
        if (retDesc.equals("V")) {
            method.visitInsn(RETURN);
        }

        method.visitMaxs(-1, -1);
        method.visitEnd();
        method = null;
        variableCounter = savedVarCounter;
        return null;
    }

    private Object constructorDeclaration(ConstructorDeclaration node) {
        int savedVarCounter = variableCounter;
        variableCounter = 0;
        variables.clear();

        List<TType> paramTypes = new ArrayList<>();
        if (node.parameters() instanceof FormalParameters fp) {
            for (FormalParameter p : fp.parameters()) {
                if (p instanceof IdenParameter ip) {
                    paramTypes.add(ip.type());
                }
            }
        }

        String descriptor = methodDescriptor(new PrimitiveType(List.of(), BasicType._void), paramTypes);
        method = container.visitMethod(ACC_PUBLIC, "<init>", descriptor, null, null);
        method.visitCode();

        // super() call
        method.visitVarInsn(ALOAD, 0);
        method.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);

        // Field initializers
        for (Declaration d : classDeclarations) {
            if (d instanceof StVar stVar && !stVar.modifiers().stream()
                    .anyMatch(m -> m instanceof Keyword kw && kw == Keyword._static)) {
                for (VarDeclarator vd : stVar.declarators()) {
                    if (vd.initializer() != null) {
                        method.visitVarInsn(ALOAD, 0);
                        run(vd.initializer());
                        String fn = vd.id().name().name();
                        method.visitFieldInsn(PUTFIELD, containerName, fn, fieldDescriptor(stVar.type()));
                    }
                }
            }
        }

        boolean savedClassMember = isClassMember;
        isClassMember = false;

        // Parameter slots start at 1 (slot 0 = this)
        int slot = 1;
        if (node.parameters() instanceof FormalParameters fp) {
            for (FormalParameter p : fp.parameters()) {
                if (p instanceof IdenParameter ip) {
                    Type asmType = asmType(ip.type());
                    variables.put(ip.name().name(), new Pair<>(slot, asmType));
                    slot += asmType.getSize();
                }
            }
        }

        variableCounter = slot;

        run(node.body());

        method.visitInsn(RETURN);
        method.visitEnd();
        method.visitMaxs(-1, -1);
        method = null;
        variableCounter = savedVarCounter;
        isClassMember = savedClassMember;
        return null;
    }

    private Object stIf(StIf node) {
        Label elseLabel = new Label();
        Label endLabel = new Label();
        boolean hasElse = node.if_false() != null;

        run(node.cond());
        method.visitJumpInsn(IFEQ, hasElse ? elseLabel : endLabel);
        run(node.if_true());
        if (hasElse) {
            method.visitJumpInsn(GOTO, endLabel);
            method.visitLabel(elseLabel);
            run(node.if_false());
        }
        method.visitLabel(endLabel);
        return null;
    }

    private Object stWhile(StWhile node) {
        Label startLabel = new Label();
        Label endLabel = new Label();
        method.visitLabel(startLabel);
        run(node.cond());
        method.visitJumpInsn(IFEQ, endLabel);
        run(node.body());
        method.visitJumpInsn(GOTO, startLabel);
        method.visitLabel(endLabel);
        return null;
    }

    private Object stFor(StFor node) {
        for (Statement stmt : node.init()) {
            run(stmt);
        }
        Label startLabel = new Label();
        Label endLabel = new Label();
        method.visitLabel(startLabel);
        if (node.cond() != null) {
            run(node.cond());
            method.visitJumpInsn(IFEQ, endLabel);
        }
        run(node.body());
        for (Statement stmt : node.iter()) {
            run(stmt);
        }
        method.visitJumpInsn(GOTO, startLabel);
        method.visitLabel(endLabel);
        return null;
    }

    private Object stReturn(StReturn node) {
        if (node.expression() != null) {
            run(node.expression());
            method.visitInsn(IRETURN);
        } else {
            method.visitInsn(RETURN);
        }
        return null;
    }

    // endregion
}
