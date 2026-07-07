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
}
