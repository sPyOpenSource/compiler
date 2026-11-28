package norswap.lang.java;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import norswap.autumn.Autumn;
import norswap.autumn.ParseOptions;
import norswap.autumn.ParseResult;
import norswap.lang.backend.CompilationResult;
import norswap.lang.backend.GeneratedClass;
import norswap.lang.backend.JavaBytecodeCompiler;
import norswap.lang.java.ast.JavaFile;
import norswap.lang.java.ast.TypeDeclaration;
import norswap.utils.Util;

/**
 * Standalone command-line program: parses a Java source file and emits JVM class file(s).
 *
 * <p>Usage:
 * <pre>
 *   java norswap.lang.backend.JavaToClassFile &lt;input.java&gt; [outputDir]
 * </pre>
 *
 * <p>Reads {@code input.java}, parses it with {@link JavaGrammar}, compiles each top-level
 * type declaration with {@link JavaBytecodeCompiler}, and writes the resulting {@code .class}
 * files to {@code outputDir} (default: the current working directory).
 *
 * <h3>Pipeline</h3>
 * <ul>
 *     <li>{@code .java} source &rarr; {@link JavaGrammar} (Autumn parser) &rarr; {@link JavaFile} AST</li>
 *     <li>{@link JavaFile} AST &rarr; {@link JavaBytecodeCompiler} (ASM emitter) &rarr; JVM bytecode</li>
 *     <li>bytecode &rarr; {@link GeneratedClass} &rarr; {@code .class} file on disk</li>
 * </ul>
 *
 * <h3>Known limitation</h3>
 * <p>The current {@link JavaBytecodeCompiler} names each generated class by its simple name
 * only (it does not yet incorporate the {@code package} declaration into the class' internal
 * binary name). Consequently, emitted class files are placed directly in {@code outputDir},
 * not in a package subdirectory. If the same source file contains multiple top-level type
 * declarations, each is compiled in isolation so that every class is emitted.
 */
public final class JavaToClassFile
{
    public static void main(String[] args)
    {
        if (args.length < 1 || args.length > 2) {
            System.err.println("Usage: JavaToClassFile <input.java> [outputDir]");
            System.exit(1);
        }

        Path input = Paths.get(args[0]);
        Path outputDir = args.length >= 2 ? Paths.get(args[1]) : Paths.get(".");

        try {
            int written = compile(input, outputDir);
            System.out.println("Wrote " + written + " class file(s) to "
                + outputDir.toAbsolutePath());
        } catch (IOException e) {
            System.err.println("Error: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }

    /**
     * Parse and compile a Java source file, writing class files to {@code outputDir}.
     *
     * @return the number of class files written
     * @throws IOException if the input cannot be read or a class file cannot be written
     */
    public static int compile(Path input, Path outputDir) throws IOException
    {
        if (!Files.isRegularFile(input)) {
            throw new IllegalArgumentException("not a regular file: " + input);
        }

        String source = new String(Files.readAllBytes(input), StandardCharsets.UTF_8);

        JavaGrammar grammar = new JavaGrammar();
        ParseOptions options = ParseOptions.builder().recordCallStack(true).get();
        ParseResult parseResult = Autumn.parse(grammar.root, source, options);

        if (!parseResult.fullMatch) {
            throw new IllegalStateException("parse failed: " + parseResult);
        }

        JavaFile ast = Util.cast(parseResult.topValue());
        List<TypeDeclaration> declarations = ast.type_declarations();

        if (declarations.isEmpty()) {
            throw new IllegalStateException("no type declarations found in " + input);
        }

        JavaBytecodeCompiler compiler = new JavaBytecodeCompiler();
        int count = 0;

        for (TypeDeclaration decl : declarations) {
            // Compile each top-level type declaration in isolation so that every class is
            // emitted. The compiler keeps a single `container` field, so compiling the whole
            // JavaFile at once would retain only the last declaration's class.
            JavaFile single = new JavaFile(ast.package_declaration(), List.of(), List.of(decl));
            CompilationResult result = compiler.compile(single);

            writeClassFile(outputDir, result.mainClass);
            count++;

            for (GeneratedClass structure : result.structures) {
                writeClassFile(outputDir, structure);
                count++;
            }
        }

        return count;
    }

    /**
     * Write a {@link GeneratedClass} to disk under {@code outputDir}.
     *
     * <p>The output path is derived from the class' (dot-separated) binary name, with dots
     * replaced by {@code /} and a {@code .class} suffix appended. Any missing parent
     * directories are created.
     */
    private static void writeClassFile(Path outputDir, GeneratedClass gc) throws IOException
    {
        String relativePath = gc.binaryName().replace('.', '/') + ".class";
        Path outFile = outputDir.resolve(relativePath);

        if (outFile.getParent() != null) {
            Files.createDirectories(outFile.getParent());
        }

        Files.write(outFile, gc.bytes());
    }
}
