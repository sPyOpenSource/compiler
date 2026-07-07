# Java to Bytecode Compiler — Design

## Goal

Add a bytecode compiler pass to the existing Java grammar/parser in this project. The
compiler walks the Java AST (produced by the existing `JavaGrammar`) and emits JVM class files
using ASM. First version targets a minimal Java 8 subset.

## Architecture

```
Java source → Lexer → JavaGrammar → JavaFile AST → JavaBytecodeCompiler → ClassWriter → .class files
```

The compiler lives in `src/norswap/lang/backend/` and reuses existing utilities:

- `AsmUtils` — helper methods for common ASM patterns
- `TypeUtils` — type → descriptor/method descriptor conversions
- `GeneratedClass` — (name, byte[]) tuple
- `CompilationResult` — holds generated classes, provides `load()` and `callMain()`
- `ByteArrayClassLoader` — loads compiled classes in-memory

The compiler does NOT do semantic analysis (for now). It assumes well-formed input for the
supported subset. Complex features (overload resolution, type inference, generics) throw
`UnsupportedOperationException` with a clear message.

## Supported Subset (v1)

### Classes
- Public classes only
- Single inheritance (`extends`), no `implements` (interfaces deferred)
- `Object` as default superclass
- `java.lang.*` available without import (handled by the user's classpath at runtime)

### Fields
- Instance and static fields of primitive and reference types
- Access flags: `public`, `private`, `static`
- No `final`-related bytecode enforcement
- Field initializers like `int x = 5;` are handled by the constructor — the declaration emits `visitField` only, the constructor emits the `<init>` bytecode for initialization. No `<clinit>` generated for v1.

### Methods
- Instance and static methods with primitive/`void`/`String`/class-type return
- Constructors: first instruction is `ALOAD 0` + `INVOKESPECIAL java/lang/Object.<init>:()V`, then field initializers in declaration order, then constructor body
- `main(String[])` entry point
- `System.out.println(...)` as the basic output mechanism

### Types
- Primitives: `int`, `long`, `float`, `double`, `boolean`, `char`, `void`
- Reference types: `String`, user classes
- One-dimensional arrays of primitives and `String`

### Control Flow
- `if` / `else`
- `while`
- `for` (desugar to while)
- `return` with/without value
- Block statements `{ }`

### Expressions
- Literals: `int`, `long`, `float`, `double`, `boolean`, `char`, `String`, `null`
- Arithmetic: `+`, `-`, `*`, `/`, `%` (int and float)
- Comparison: `==`, `!=`, `<`, `>`, `<=`, `>=`
- Logical: `&&`, `||`, `!` (short-circuit)
- Unary: `-` (negation)
- Field access: `obj.field`, `Class.field`
- Method call: `obj.method(args)`, `Class.method(args)`
- Constructor: `new ClassName(args)`
- Array: `new int[n]`, `arr[i]`, `arr[i] = val`
- `this`, `null`
- Parenthesized expressions

### Excluded (for now)
- Generics (type erasure could be added but skipped for v1)
- Interfaces, enums, annotations
- Inner/anonymous classes
- Exceptions (`try`/`catch`/`finally`), `throw`
- `switch`, `do-while`, enhanced for
- `break`, `continue` with labels
- Lambdas and method references (Java 8+)
- `String` switch, `enum` switch
- `var` (Java 10+)
- Any `java.*` usage beyond `System.out.println` and `String`
- Multiple source-file compilation — one class per compilation

## Class Compilation

For each `TypeDeclaration`:

1. Determine JVM binary name from `PackageDeclaration` + class name
2. Call `ClassWriter(COMPUTE_FRAMES)` (reuse ASM compute frames)
3. Emit `visit(V1_8, ACC_PUBLIC, binaryName, null, "java/lang/Object", null)`
4. For each `Declaration`:
   - `FieldDeclaration` → `visitField(...)`
   - `MethodDeclaration` → emit method body via `MethodVisitor`
   - `ConstructorDeclaration` → emit `<init>` via `MethodVisitor`
5. `visitEnd()` → `toByteArray()` → wrap in `GeneratedClass`

## Method Compilation

Each method gets a `MethodVisitor` from the class's `ClassWriter`.

**Local variable allocation:**
- Slot 0 = `this` (non-static methods only)
- Slots 1..n = parameters (in declaration order)
- Subsequent slots = local variables (assigned sequentially)

Exact slot assignment follows JVM spec: `long` and `double` occupy two slots, all other types occupy one.

**Statement compilation (all use the same label-based branch patterns as the existing Sigh `BytecodeCompiler`):**

| Statement | Bytecode strategy |
|-----------|------------------|
| `if(cond) t else f` | `cond → IFEQ elseLabel; t; GOTO endLabel; elseLabel: f; endLabel:` |
| `while(cond) body` | `startLabel: cond → IFEQ endLabel; body; GOTO startLabel; endLabel:` |
| `for(init; cond; update) body` | desugar to `init; while(cond) { body; update; }` |
| `return val` | type-specific `XRETURN` (`IRETURN`, `LRETURN`, `DRETURN`, `ARETURN`, `RETURN`) |
| `{ stmts }` | sequential compilation |
| `int x = expr` | `expr → ISTORE idx` (type-specific store) |

**Adjustments for top-level code in `main`:**
- If static method `main`, no slot 0 for `this`
- Wrap primitive return values for `Object`-returning contexts if needed (deferred — for now handle primitive return directly)

## Expression Compilation

Expressions compile to bytecode that leaves the result on the stack.

| Expression | Bytecode |
|------------|----------|
| `int lit` | `LDC` / `BIPUSH` / `SIPUSH` |
| `long lit` | `LDC2_W` |
| `float/double lit` | `LDC` / `DCONST_0` etc. |
| `"str"` | `LDC` |
| `true` / `false` | `ICONST_1` / `ICONST_0` |
| `null` | `ACONST_NULL` |
| `this` | `ALOAD 0` |
| `a + b` etc. | arithmetic opcode based on type (`IADD`/`LADD`/`FADD`/`DADD`) |
| `a < b` etc. | `LCMP`/`DCMPG`/`DCMPL` + `IFxx` jump pattern → `ICONST_0/1` |
| `a && b` | short-circuit (same pattern as Sigh) |
| `a \|\| b` | short-circuit (same pattern as Sigh) |
| `!a` | `IF_ZERO` → `ICONST_0/1` |
| `-a` | `INEG` / `LNEG` / `DNEG` |
| `obj.field` | `GETFIELD binaryName descriptor` |
| `Class.field` | `GETSTATIC binaryName descriptor` |
| `obj.method(args)` | `INVOKEVIRTUAL` + args |
| `Class.method(args)` | `INVOKESTATIC` + args |
| `System.out.println(x)` | `GETSTATIC System.out` + `x` → `INVOKEVIRTUAL PrintStream.println` |
| `new Class(args)` | `NEW Class` `DUP` `INVOKESPECIAL <init>` |
| `new int[n]` | `ILOAD n` `NEWARRAY T_INT` (type-specific) |
| `arr[i]` | `arr` `i` → `IALOAD` (type-specific) |
| `arr[i] = v` | `arr` `i` `v` → `IASTORE` (type-specific) |
| `(expr)` | recursive compilation |

### Method Dispatch

Method dispatch uses the AST node directly:

- For `obj.method(...)` → find `MethodDeclaration` from the AST, emit `INVOKEVIRTUAL`
- For `Class.method(...)` → find `MethodDeclaration` with `static` modifier, emit `INVOKESTATIC`
- For constructors → `NEW` + `DUP` + `INVOKESPECIAL <init>`

No virtual dispatch table — the AST tells us exactly which method is being called. This works for
the minimal subset but would need proper method resolution for overloaded/inherited methods.

### Type to Opcode Mapping

Leverage ASM's `Type.getOpcode(...)` for loading/storing/returning based on the Java AST's
`TType` nodes. The mapping maps:

| Java AST Type | ASM Type |
|---------------|----------|
| `PrimitiveType` (INT) | `Type.INT_TYPE` |
| `PrimitiveType` (LONG) | `Type.LONG_TYPE` |
| `PrimitiveType` (FLOAT) | `Type.FLOAT_TYPE` |
| `PrimitiveType` (DOUBLE) | `Type.DOUBLE_TYPE` |
| `PrimitiveType` (BOOLEAN) | `Type.BOOLEAN_TYPE` |
| `PrimitiveType` (CHAR) | `Type.CHAR_TYPE` |
| `PrimitiveType` (VOID) | `Type.VOID_TYPE` |
| `ClassType("String")` | `Type.getType("Ljava/lang/String;")` |
| `ClassType(other)` | `Type.getObjectType("pkg/Name")` |
| `ArrayType(base, dims)` | recursive + `[` prefix |

## Field Descriptors

Use existing `fieldDescriptor(...)` from `TypeUtils` (or an equivalent mapped from TType). For
primitives use the standard JVM base type characters (`I`, `J`, `F`, `D`, `Z`, `C`, `B`, `S`),
for references use `Lfully/qualified/Name;`, for arrays use `[<component descriptor>`.

## Output

`CompilationResult` holds all generated classes. Tests call `CompilationResult.callMain(...)`
and capture stdout for assertion — same pattern as the existing `BytecodeTest`.

## Testing

Tests in `test/lang/java/BytecodeTest.java`. Pattern:

```java
@Test public void testBasicClass() {
    check("class Foo {" +
          "  public static void main(String[] args) {" +
          "    System.out.println(\"hello\");" +
          "  }" +
          "}", "hello");
}
```

The `check` helper:
1. Parses source with existing `JavaGrammar`
2. Passes `JavaFile` AST to `JavaBytecodeCompiler`
3. Loads the resulting class via `ByteArrayClassLoader`
4. Calls `main(String[])` via reflection
5. Captures stdout and asserts against expected output

### Test Plan

1. **Hello world** — single class, `main`, `System.out.println`
2. **Primitive locals** — `int`, `long`, `double`, `boolean` declarations and arithmetic
3. **Control flow** — `if`/`else`, `while`, `for` with arithmetic in loop body
4. **Methods** — static methods with arguments and return values
5. **Constructors** — object construction with field initialization
6. **Fields** — instance and static field read/write
7. **Strings** — concatenation and `System.out.println`
8. **Arrays** — creation, indexing, assignment

## Future Work

- Generics via type erasure
- Inheritance and virtual dispatch
- Interfaces
- Exceptions (`try`/`catch`/`finally`)
- Enums (`enum` keyword → `java.lang.Enum` subclass)
- Lambdas (`invokedynamic`)
- Multi-file compilation with classpath resolution
- Semantic analysis pass (type checking, overload resolution, definite assignment)
