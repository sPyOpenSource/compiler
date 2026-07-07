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
    }

    @Test public void placeholder() {}
}
