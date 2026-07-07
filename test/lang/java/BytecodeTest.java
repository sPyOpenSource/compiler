package lang.java;

import norswap.autumn.Autumn;
import norswap.autumn.ParseOptions;
import norswap.autumn.ParseResult;
import norswap.lang.backend.ByteArrayClassLoader;
import norswap.lang.backend.CompilationResult;
import norswap.lang.backend.JavaBytecodeCompiler;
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

    @Test public void testLocalVar() {
        check("class Foo { public static void main(String[] a) { int x = 42; System.out.println(x); } }",
            "42");
    }

    @Test public void testArithmetic() {
        check("class Foo { public static void main(String[] a) { int x = 6 * 7; System.out.println(x); } }",
            "42");
    }

    @Test public void testAssignment() {
        check("class Foo { public static void main(String[] a) { int x = 1; x = x + 1; System.out.println(x); } }",
            "2");
    }

    @Test public void testComparison() {
        check("class Foo { public static void main(String[] a) { System.out.println(1 < 2); } }",
            "true");
    }

    @Test public void testBooleanAnd() {
        check("class Foo { public static void main(String[] a) { System.out.println(1 < 2 && 3 < 4); } }",
            "true");
    }

    @Test public void testIfElse() {
        check("class Foo { public static void main(String[] a) {"
            + " int x = 5; if (x > 3) System.out.println(\"big\");"
            + " else System.out.println(\"small\"); } }",
            "big");
    }

    @Test public void testWhile() {
        check("class Foo { public static void main(String[] a) {"
            + " int x = 1; while (x <= 3) { System.out.println(x); x = x + 1; } } }",
            "1\n2\n3");
    }

    @Test public void testFor() {
        check("class Foo { public static void main(String[] a) {"
            + " int s = 0; for (int i = 1; i <= 3; i = i + 1) s = s + i;"
            + " System.out.println(s); } }",
            "6");
    }

    @Test public void testNestedIf() {
        check("class Foo { public static void main(String[] a) {"
            + " int x = 1; int y = 2;"
            + " if (x < y) if (x > 0) System.out.println(\"ok\");"
            + " else System.out.println(\"nope\"); } }",
            "ok");
    }
}
