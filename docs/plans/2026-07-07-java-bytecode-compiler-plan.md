# Java Bytecode Compiler Implementation Plan

> **For Hermes:** Use subagent-driven-development skill to implement this plan task-by-task.

**Goal:** Create a `JavaBytecodeCompiler` that walks the existing Java AST and emits JVM class files via ASM.

**Architecture:** Single `JavaBytecodeCompiler` class in `norswap.lang.backend` with a tree visitor pattern (matching the existing Sigh `BytecodeCompiler`). Maps Java AST types (`TType`) to ASM types using a dedicated utility. Uses `AsmUtils`, `CompilationResult`, `GeneratedClass` from the existing backend.

**Tech Stack:** Java 8, ASM 9+, existing Autumn/parser infra

---

### Task 1: Create test skeleton and verify project builds

**Objective:** Set up the test class and confirm the project compiles/runs with a baseline test.

**Files:**
- Create: `test/lang/java/BytecodeTest.java`
- Reference: `test/lang/rust/BytecodeTest.java`

**Step 1: Create test skeleton**

```java
package lang.java;

import norswap.autumn.Autumn;
import norswap.autumn.ParseOptions;
import norswap.autumn.ParseResult;
import norswap.lang.backend.ByteArrayClassLoader;
import norswap.lang.backend.CompilationResult;
import norswap.lang.java.JavaGrammar;
import norswap.lang.java.ast.JavaFile;
import norswap.utils.IO;
import org.junit.Test;

import static norswap.utils.Util.cast;
import static org.junit.Assert.assertEquals;

@SuppressWarnings("FieldCanBeLocal")
public class BytecodeTest
{
    public void check (String input, String expected)
    {
        JavaGrammar grammar = new JavaGrammar();
        ParseOptions options = ParseOptions.builder().recordCallStack(true).get();
        ParseResult parseResult = Autumn.parse(grammar.root, input, options);
        if (!parseResult.fullMatch) throw new AssertionError(parseResult.toString());

        JavaFile ast = cast(parseResult.topValue());
        // TODO: compile with JavaBytecodeCompiler once it exists

        if (expected != null) {
            // placeholder: will assert after compiler is built
        }
    }

    // placeholder test — will be replaced with real tests
    @Test public void placeholder() {}
}
```

**Step 2: Verify it compiles and runs**

Run: `ant test` (or `javac` equivalent from the project — check `build.xml`)  
Expected: placeholder test passes (zero assertions).

**Step 3: Commit**

```bash
git add test/lang/java/BytecodeTest.java
git commit -m "test: add BytecodeTest skeleton for Java bytecode compiler"
```

---

### Task 2: Create JavaBytecodeCompiler — scaffold and type mapping

**Objective:** Create the compiler class with the visitor pattern, type-to-ASM mapping, and a stub compilation method.

**Files:**
- Create: `src/norswap/lang/backend/JavaBytecodeCompiler.java`
- Reference: `src/norswap/lang/backend/BytecodeCompiler.java`
- Reference: `src/norswap/lang/java/ast/PrimitiveType.java`, `BasicType.java`, `ClassType.java`, `ClassTypePart.java`, `ArrayType.java`

**Step 1: Map TType → ASM Type**

Create a helper method inside `JavaBytecodeCompiler`:

```java
import org.objectweb.asm.Type;
import norswap.lang.java.ast.*;

private static Type asmType(TType ttype) {
    if (ttype instanceof PrimitiveType prim) {
        return switch (prim.name()) {
            case _int     -> Type.INT_TYPE;
            case _long    -> Type.LONG_TYPE;
            case _float   -> Type.FLOAT_TYPE;
            case _double  -> Type.DOUBLE_TYPE;
            case _boolean -> Type.BOOLEAN_TYPE;
            case _char    -> Type.CHAR_TYPE;
            case _byte    -> Type.BYTE_TYPE;
            case _short   -> Type.SHORT_TYPE;
            case _void    -> Type.VOID_TYPE;
        };
    }
    if (ttype instanceof ClassType cls) {
        // build from parts: join parts with '/'
        String internal = cls.parts().stream()
            .map(p -> p.name().name())
            .collect(Collectors.joining("/"));
        return Type.getObjectType(internal);
    }
    if (ttype instanceof ArrayType arr) {
        return Type.getType("[" + asmType(arr.stem()).getDescriptor());
    }
    throw new UnsupportedOperationException("unsupported type: " + ttype);
}
```

And `fieldDescriptor`/`methodDescriptor` helpers that work with `TType`:

```java
private static String fieldDescriptor(TType type) {
    return asmType(type).getDescriptor();
}

private static String methodDescriptor(TType returnType, List<? extends TType> paramTypes) {
    StringBuilder b = new StringBuilder("(");
    for (TType p : paramTypes) b.append(fieldDescriptor(p));
    b.append(")");
    b.append(fieldDescriptor(returnType));
    return b.toString();
}
```

**Step 2: Create the compiler scaffold**

```java
package norswap.lang.backend;

import norswap.lang.java.ast.*;
import norswap.lang.java.ast.expr.*;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import norswap.utils.visitors.ValuedVisitor;
import static org.objectweb.asm.Opcodes.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;

public class JavaBytecodeCompiler
{
    private final ValuedVisitor<Object, Object> visitor = new ValuedVisitor<>();

    private String containerName;
    private ClassWriter container;
    private MethodVisitor method;
    private int variableCounter = 0;
    private final HashMap<String, Integer> variables = new HashMap<>();
    private boolean isStaticMethod = false;

    public JavaBytecodeCompiler() {
        // expressions
        visitor.register(Literal.class,           this::literal);
        visitor.register(BinaryExpression.class,  this::binaryExpression);
        visitor.register(UnaryExpression.class,   this::unaryExpression);
        visitor.register(Identifier.class,        this::identifier);
        visitor.register(MethodCall.class,        this::methodCall);
        visitor.register(Constructor.class,       this::constructorExpr);
        visitor.register(ArrayAccess.class,       this::arrayAccess);
        visitor.register(ArrayConstructorCall.class, this::arrayConstructorCall);
        visitor.register(ParenExpression.class,   this::parenExpression);
        visitor.register(DotIden.class,           this::dotIden);
        visitor.register(This.class,              this::thisExpr);

        // statements & declarations
        visitor.register(JavaFile.class,          this::javaFile);
        visitor.register(TypeDeclaration.class,   this::typeDeclaration);
        visitor.register(Block.class,             this::block);
        visitor.register(StVar.class,             this::stVar);
        visitor.register(MethodDeclaration.class, this::methodDeclaration);
        visitor.register(ConstructorDeclaration.class, this::constructorDeclaration);
        visitor.register(StIf.class,              this::ifStmt);
        visitor.register(StWhile.class,           this::whileStmt);
        visitor.register(StFor.class,             this::forStmt);
        visitor.register(StReturn.class,          this::returnStmt);
    }
    // ... rest will be filled in subsequent tasks
}
```

**Step 3: Add compile entry point**

```java
public CompilationResult compile(JavaFile file) {
    run(file);
    byte[] bytecode = container.toByteArray();
    GeneratedClass mainClass = new GeneratedClass(containerName, bytecode);
    return new CompilationResult(mainClass, List.of());
}

private Object run(Object node) {
    return visitor.apply(node);
}
```

**Step 4: Stub `javaFile` and `typeDeclaration`**

```java
private Object javaFile(JavaFile file) {
    // stub — will be filled in task 3
    return null;
}

private Object typeDeclaration(TypeDeclaration decl) {
    // stub — will be filled in task 3
    return null;
}
```

**Step 5: Commit**

```bash
git add src/norswap/lang/backend/JavaBytecodeCompiler.java
git commit -m "feat: scaffold JavaBytecodeCompiler with type mapping"
```

---

### Task 3: Implement class and field compilation

**Objective:** Compile a class with fields only (no methods yet). Emit `visitField` for `StVar` inside a class body.

**Files:**
- Modify: `src/norswap/lang/backend/JavaBytecodeCompiler.java`

**Step 1: Implement `javaFile`**

```java
private Object javaFile(JavaFile file) {
    for (TypeDeclaration typeDecl : file.type_declarations()) {
        run(typeDecl);
    }
    return null;
}
```

**Step 2: Implement `typeDeclaration`**

```java
private Object typeDeclaration(TypeDeclaration decl) {
    // build binary name from package + class name
    // For now: use simple class name as binary name
    this.containerName = decl.name().name();
    container = new ClassWriter(ClassWriter.COMPUTE_FRAMES);

    String superName = "java/lang/Object";
    if (!decl.extended().isEmpty()) {
        TType ext = decl.extended().get(0);
        superName = asmType(ext).getInternalName();
    }

    String[] interfaces = decl.implemented().stream()
        .map(i -> asmType(i).getInternalName())
        .toArray(String[]::new);

    container.visit(V1_8, ACC_PUBLIC, containerName, null, superName,
        interfaces.length > 0 ? interfaces : null);

    for (Declaration d : decl.declarations()) {
        if (d instanceof StVar stVar) {
            run(stVar); // field declarations in class context
        }
        // methods and constructors handled later
    }

    // generate default constructor if none provided
    boolean hasConstructor = decl.declarations().stream()
        .anyMatch(d -> d instanceof ConstructorDeclaration);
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
```

**Step 3: Field compilation (context-dependent)**

When `StVar` appears as a class member (we'll use a boolean flag `isClassMember`):

```java
private boolean isClassMember = false;

// In typeDeclaration, before processing declarations:
this.isClassMember = true;
for (Declaration d : decl.declarations()) { ... }
this.isClassMember = false;
```

```java
private Object stVar(StVar node) {
    if (isClassMember) {
        // field declaration
        for (VarDeclarator declarator : node.declarators()) {
            int access = ACC_PUBLIC; // simplified — could parse modifiers
            String name = declarator.id().name().name();
            String desc = fieldDescriptor(node.type());
            container.visitField(access, name, desc, null, null);
        }
    } else {
        // local variable declaration (handled in task 5)
        // TODO
    }
    return null;
}
```

**Step 4: Commit**

```bash
git add src/norswap/lang/backend/JavaBytecodeCompiler.java
git commit -m "feat: compile class structure and fields"
```

---

### Task 4: Implement main method and hello world test

**Objective:** Compile `main(String[])` method with `System.out.println` — the first end-to-end test.

**Files:**
- Modify: `src/norswap/lang/backend/JavaBytecodeCompiler.java`
- Modify: `test/lang/java/BytecodeTest.java`

**Step 1: Implement `methodDeclaration` with `main` support**

```java
private Object methodDeclaration(MethodDeclaration node) {
    String name = node.name().name();
    boolean isStatic = node.modifiers().stream()
        .anyMatch(m -> m.kind() == Modifier.Kind.STATIC);
    this.isStaticMethod = isStatic;

    // Save surrounding state
    int savedVarCounter = variableCounter;
    variableCounter = 0;

    // Compute descriptor from return type + parameter types
    List<TType> paramTypes = new ArrayList<>();
    if (node.parameters() instanceof FormalParameters fp) {
        for (FormalParameter p : fp.parameters()) {
            if (p instanceof IdenParameter ip) {
                paramTypes.add(ip.type());
            }
        }
    }

    String descriptor = methodDescriptor(
        node.return_type() != null ? node.return_type() : new PrimitiveType(List.of(), BasicType._void),
        paramTypes);

    method = container.visitMethod(ACC_PUBLIC | (isStatic ? ACC_STATIC : 0),
        name, descriptor, null, null);
    method.visitCode();

    // Parameter variable indices
    if (!isStatic) {
        // slot 0 = this
        // Parameters start at slot 1
        int slot = 1;
        if (node.parameters() instanceof FormalParameters fp) {
            for (FormalParameter p : fp.parameters()) {
                if (p instanceof IdenParameter ip) {
                    variables.put(ip.name().name(), slot);
                    slot += asmType(ip.type()).getSize();
                }
            }
        }
    } else {
        int slot = 0;
        if (node.parameters() instanceof FormalParameters fp) {
            for (FormalParameter p : fp.parameters()) {
                if (p instanceof IdenParameter ip) {
                    variables.put(ip.name().name(), slot);
                    slot += asmType(ip.type()).getSize();
                }
            }
        }
    }

    if (node.body() != null) {
        run(node.body());
    }

    // Ensure return if void
    String retDesc = descriptor.substring(descriptor.indexOf(')') + 1);
    if (retDesc.equals("V")) {
        method.visitInsn(RETURN);
    }

    method.visitEnd();
    method.visitMaxs(-1, -1);

    method = null;
    variableCounter = savedVarCounter;
    return null;
}
```

**Step 2: Implement basic expression stubs**

For the hello world test, we need:
- `Block` — compile statements sequentially
- `StExpr`/expression statements — compile expression, pop unused value
- `MethodCall` with `System.out.println` pattern
- `Identifier` for name references

```java
private Object block(Block node) {
    for (Statement stmt : node.statements()) {
        if (stmt instanceof StExpr sexpr) {
            run(sexpr.expression());
            // pop if not void
        } else {
            run(stmt);
        }
    }
    return null;
}
```

But we also need `StExpr` — let me check what it is.

(StExpr doesn't exist in Java AST — statements that are expression evaluations are just Expression nodes directly in the Block's statement list since Expression extends Statement. So we just `run(stmt)` directly.)

For `MethodCall`:
```java
private Object methodCall(MethodCall node) {
    // Check for System.out.println pattern
    if (node.receiver() instanceof DotIden dot
        && dot.id().name().equals("out")
        && dot.operand() instanceof Identifier id
        && id.name().equals("System")
        && node.name().name().equals("println")) {
        // GETSTATIC java/lang/System.out
        method.visitFieldInsn(GETSTATIC, "java/lang/System", "out", "Ljava/io/PrintStream;");
        // compile arguments
        for (Expression arg : node.args()) {
            run(arg);
        }
        // INVOKEVIRTUAL PrintStream.println
        // Determine println descriptor from arg type
        String printlnDesc = "(Ljava/lang/String;)V";
        method.visitMethodInsn(INVOKEVIRTUAL, "java/io/PrintStream", "println", printlnDesc, false);
        return null;
    }

    // General method call — for now, throw
    throw new UnsupportedOperationException("only System.out.println supported");
}
```

For `Identifier`:
```java
private Object identifier(Identifier node) {
    Integer slot = variables.get(node.name());
    if (slot != null) {
        method.visitVarInsn(ILOAD, slot); // FIXME: type-specific load
    }
    return null;
}
```

**Step 3: Update the test**

```java
public void check(String input, String expected) {
    JavaGrammar grammar = new JavaGrammar();
    ParseOptions options = ParseOptions.builder().recordCallStack(true).get();
    ParseResult parseResult = Autumn.parse(grammar.root, input, options);
    if (!parseResult.fullMatch) throw new AssertionError(parseResult.toString());

    JavaFile ast = cast(parseResult.topValue());
    JavaBytecodeCompiler compiler = new JavaBytecodeCompiler();
    CompilationResult result = compiler.compile(ast);

    ByteArrayClassLoader loader = new ByteArrayClassLoader();
    Class<?> mainClass = result.load(loader);

    String capture = IO.captureStdout(() -> {
        CompilationResult.callMain(mainClass);
        return null;
    }).a;

    if (!expected.isEmpty())
        expected = expected + "\n";

    assertEquals(capture, expected);
}

@Test public void testHelloWorld() {
    check("class Foo { public static void main(String[] args) { System.out.println(\"hello\"); } }",
        "hello");
}
```

**Step 4: Run test**

Run the test. Expected: test passes.

**Step 5: Handle primitive and reference types in identifier**

Fix the `identifier` method to use type-specific load opcodes.

**Step 6: Commit**

```bash
git add src/norswap/lang/backend/JavaBytecodeCompiler.java test/lang/java/BytecodeTest.java
git commit -m "feat: compile main method with System.out.println"
```

---

### Task 5: Implement local variable declarations and assignments

**Objective:** Support `int x = 5;`, `x = 10;`, and reading variable values.

**Files:**
- Modify: `src/norswap/lang/backend/JavaBytecodeCompiler.java`

**Step 1: Implement `stVar` for local variables**

```java
// In stVar, handle non-class-member case:
if (!isClassMember) {
    for (VarDeclarator declarator : node.declarators()) {
        String name = declarator.id().name().name();
        Type asmType = asmType(node.type());
        int index = variableCounter;
        variableCounter += asmType.getSize();
        variables.put(name, index);

        if (declarator.initializer() != null) {
            run(declarator.initializer());
            // implicit conversion if needed?
            method.visitVarInsn(asmType.getOpcode(ISTORE), index);
        }
    }
}
```

**Step 2: Handle assignment expressions via BinaryExpression**

When `BinaryOperator.ASSIGNMENT`:
```java
if (node.operator() == BinaryOperator.ASSIGNMENT) {
    // left: compile as l-value
    if (node.left() instanceof Identifier id) {
        run(node.right());
        Integer slot = variables.get(id.name());
        Type type = asmType(/* need type info */);
        method.visitVarInsn(type.getOpcode(ISTORE), slot);
        // dup if we need the value
    } else {
        throw new UnsupportedOperationException("complex assignment LHS");
    }
    return null;
}
```

**Step 3: Handle arithmetic expressions**

Implement `binaryExpression` for ADD, SUBTRACT, MULTIPLY, DIVIDE, REMAINDER:
```java
private Object binaryExpression(BinaryExpression node) {
    if (node.operator() == BinaryOperator.ASSIGNMENT) {
        // ...assignment handling...
        return null;
    }

    run(node.left);
    run(node.right);

    // Determine opcode based on operator and type (int/long/float/double)
    // Use opcode selection similar to Sigh's BytecodeCompiler.numOperation
    int opcode = switch (node.operator()) {
        case ADD -> IADD;
        case SUBTRACT -> ISUB;
        case MULTIPLY -> IMUL;
        case DIVIDE -> IDIV;
        case REMAINDER -> IREM;
        // etc
        default -> throw new UnsupportedOperationException("op: " + node.operator());
    };
    method.visitInsn(opcode);
    return null;
}
```

**Step 4: Write test**

```java
@Test public void testLocalVars() {
    check("class Foo { public static void main(String[] args) { int x = 42; System.out.println(x); } }",
        "42");
}
```

**Step 5: Commit**

```bash
git commit -a -m "feat: local variable declarations and assignments"
```

---

### Task 6: Implement control flow (if/while/for/return)

**Objective:** Support `if`, `while`, `for`, and `return` statements.

**Files:**
- Modify: `src/norswap/lang/backend/JavaBytecodeCompiler.java`

**Step 1: if statement**

```java
private Object ifStmt(StIf node) {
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
```

**Step 2: while statement**

```java
private Object whileStmt(StWhile node) {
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
```

**Step 3: for statement (desugar to while)**

```java
private Object forStmt(StFor node) {
    // init
    for (Statement stmt : node.init()) {
        if (stmt instanceof StVar stVar) {
            // handle local var init-in-for
            // copy the stVar logic inline
            processVarDecl(stVar);
        } else {
            run(stmt);
        }
    }
    Label startLabel = new Label();
    Label endLabel = new Label();
    method.visitLabel(startLabel);
    run(node.cond());
    method.visitJumpInsn(IFEQ, endLabel);
    run(node.body());
    // update
    for (Statement stmt : node.iter()) {
        run(stmt);
    }
    method.visitJumpInsn(GOTO, startLabel);
    method.visitLabel(endLabel);
    return null;
}
```

**Step 4: return statement**

```java
private Object returnStmt(StReturn node) {
    if (node.expression() != null) {
        run(node.expression());
        method.visitInsn(IRETURN); // FIXME: type-specific return
    } else {
        method.visitInsn(RETURN);
    }
    return null;
}
```

**Step 5: Comparison operators (EQUAL_TO, NOT_EQUAL_TO, LESS_THAN, etc.)**

Add to `binaryExpression`:
```java
case LESS_THAN, GREATER_THAN, LESS_THAN_EQUAL, GREATER_THAN_EQUAL,
     EQUAL_TO, NOT_EQUAL_TO -> {
    // emit comparison → ICONST_0/ICONST_1
    Label trueLabel = new Label();
    Label endLabel = new Label();
    // LCMP for longs, for ints use IF_ICMPxx
    method.visitInsn(LCMP); // FIXME: would be ISUB for ints
    method.visitJumpInsn(IFxx, trueLabel);
    method.visitInsn(ICONST_0);
    method.visitJumpInsn(GOTO, endLabel);
    method.visitLabel(trueLabel);
    method.visitInsn(ICONST_1);
    method.visitLabel(endLabel);
}
```

**Step 6: Conditional operators (CONDITIONAL_AND, CONDITIONAL_OR)**

```java
case CONDITIONAL_AND -> {
    Label endLabel = new Label();
    run(node.left());
    method.visitInsn(DUP);
    method.visitJumpInsn(IFEQ, endLabel); // if 0, skip right
    method.visitInsn(POP);
    run(node.right());
    method.visitLabel(endLabel);
}
case CONDITIONAL_OR -> {
    Label endLabel = new Label();
    run(node.left());
    method.visitInsn(DUP);
    method.visitJumpInsn(IFNE, endLabel); // if 1, skip right
    method.visitInsn(POP);
    run(node.right());
    method.visitLabel(endLabel);
}
```

**Step 7: Unary (`LOGICAL_COMPLEMENT`)**

```java
private Object unaryExpression(UnaryExpression node) {
    if (node.operator() == UnaryOperator.LOGICAL_COMPLEMENT) {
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
    throw new UnsupportedOperationException("unary op: " + node.operator());
}
```

**Step 8: Write tests**

```java
@Test public void testIfWhile() {
    check("class Foo { public static void main(String[] args) {" +
          "  int x = 1; while (x <= 3) { System.out.println(x); x = x + 1; } } }",
          "1\n2\n3");
}
```

**Step 9: Commit**

```bash
git commit -a -m "feat: control flow - if, while, for, return"
```

---

### Task 7: Implement constructors, fields, and this

**Objective:** Support `new Foo(args)`, instance fields, `this`, and constructor compilation.

**Files:**
- Modify: `src/norswap/lang/backend/JavaBytecodeCompiler.java`

**Step 1: Constructor declaration**

```java
private Object constructorDeclaration(ConstructorDeclaration node) {
    method = container.visitMethod(ACC_PUBLIC, "<init>", constructorDescriptor(node), null, null);
    method.visitCode();
    variableCounter = 0;

    // ALWAYS call super()
    method.visitVarInsn(ALOAD, 0);
    method.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
    variableCounter = 1; // slot 0 = this

    // Process field initializers from StVar declarations before constructor body
    // This requires iterating class declarations for StVar + initializers

    // Compile constructor body
    run(node.body());

    method.visitInsn(RETURN);
    method.visitEnd();
    method.visitMaxs(-1, -1);
    method = null;
    return null;
}
```

**Step 2: Constructor expression (`new Foo()`)**

```java
private Object constructorExpr(Constructor node) {
    // type -> get internal name
    String internalName = asmType(node.type()).getInternalName();
    method.visitTypeInsn(NEW, internalName);
    method.visitInsn(DUP);
    for (Expression arg : node.args()) {
        run(arg);
    }
    // Build <init> descriptor from args
    String desc = "(..."); // build from arg types
    method.visitMethodInsn(INVOKESPECIAL, internalName, "<init>", desc, false);
    return null;
}
```

**Step 3: `this` expression**

```java
private Object thisExpr(This node) {
    method.visitVarInsn(ALOAD, 0);
    return null;
}
```

**Step 4: DotIden for field access**

```java
private Object dotIden(DotIden node) {
    run(node.operand());
    String fieldName = node.id().name();
    // Need field descriptor — lookup from type info
    // For now, assume we have type info
    throw new UnsupportedOperationException("field access needs type resolution");
}
```

**Step 5: Write tests**

```java
@Test public void testConstructor() {
    check("class Foo { Foo() { System.out.println(\"ctor\"); }" +
          "  public static void main(String[] args) { new Foo(); } }",
          "ctor");
}
```

**Step 6: Commit**

```bash
git commit -a -m "feat: constructors and field initialization"
```

---

### Task 8: Implement literal and parenthesized expressions

**Objective:** Support all literal types and parentheses.

**Files:**
- Modify: `src/norswap/lang/backend/JavaBytecodeCompiler.java`

**Step 1: Literal expression**

```java
private Object literal(Literal node) {
    Object value = node.value();
    if (value instanceof Integer i) {
        loadConstant(method, i);
    } else if (value instanceof Long l) {
        loadConstant(method, l);
    } else if (value instanceof Float f) {
        loadConstant(method, f);
    } else if (value instanceof Double d) {
        loadConstant(method, d);
    } else if (value instanceof String s) {
        method.visitLdcInsn(s);
    } else if (value instanceof Boolean b) {
        method.visitInsn(b ? ICONST_1 : ICONST_0);
    } else if (value instanceof Character c) {
        loadConstant(method, (int) c);
    } else if (value == null) {
        method.visitInsn(ACONST_NULL);
    } else {
        throw new UnsupportedOperationException("literal: " + value);
    }
    return null;
}
```

**Step 2: Parenthesized expression**

```java
private Object parenExpression(ParenExpression node) {
    return run(node.expression());
}
```

**Step 3: Add static import for AsmUtils.loadConstant**

```java
import static norswap.lang.backend.AsmUtils.loadConstant;
```

**Step 4: Write test**

```java
@Test public void testLiterals() {
    check("class Foo { public static void main(String[] args) {" +
          "  System.out.println(42); System.out.println(\"hi\");" +
          "  System.out.println(42 + 1); } }",
          "42\nhi\n43");
}
```

**Step 5: Commit**

```bash
git commit -a -m "feat: literal and parenthesized expressions"
```

---

### Task 9: Write comprehensive tests

**Objective:** Cover all supported subset features.

**Files:**
- Modify: `test/lang/java/BytecodeTest.java`

Write these tests:

```java
@Test public void testPrimitiveArithmetic() {
    check("class Foo { public static void main(String[] a) {" +
          "  int x = 2 + 3; System.out.println(x);" +
          "  int y = 10 - 4; System.out.println(y);" +
          "  int z = 3 * 4; System.out.println(z);" +
          "  int w = 10 / 3; System.out.println(w);" +
          "  int v = 10 % 3; System.out.println(v); } }",
          "5\n6\n12\n3\n1");
}

@Test public void testComparisons() {
    check("class Foo { public static void main(String[] a) {" +
          "  System.out.println(1 < 2); System.out.println(1 > 2);" +
          "  System.out.println(1 == 1); System.out.println(1 != 2); } }",
          "true\nfalse\ntrue\ntrue");
}

@Test public void testIfElse() {
    check("class Foo { public static void main(String[] a) {" +
          "  int x = 5; if (x > 3) System.out.println(\"big\");" +
          "  else System.out.println(\"small\"); } }",
          "big");
}

@Test public void testReturn() {
    // void return from main
    check("class Foo { public static void main(String[] a) {" +
          "  System.out.println(\"start\"); return; } }",
          "start");
}
```

Commit:

```bash
git add test/lang/java/BytecodeTest.java
git commit -m "test: comprehensive tests for Java bytecode compiler"
```
