/*
 * Copyright (C) 2024 xuyi
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 2
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA  02111-1307, USA.
 */

import static org.junit.Assert.*;

import compiler.Compiler;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import sjc.output.HexOut;

/**
 *
 * @author xuyi
 */
public class CompilerTest {

    @Test
    public void compileToClassFile() {
        List<File> list = new ArrayList<>();
        list.add(new File("app/demo.java"));
        Compiler.compile(list, "app");
        File classFile = new File("app/demo.class");
        assertTrue("demo.class should exist after compilation", classFile.exists());
        assertTrue("demo.class should be > 0 bytes", classFile.length() > 0);
    }

    @Test
    public void hexFormatOutput() {
        byte[] bytes = {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1};
        HexOut out = new HexOut(null, null);
        out.setAddress(0);
        out.write(bytes, 0, bytes.length);
        String result = out.toString();
        assertNotNull("HexOut should produce non-null output", result);
        assertTrue("Output should contain hex representation", result.length() > 0);
    }

    @Test
    public void classFileMagicNumber() throws IOException {
        byte[] content = Files.readAllBytes(Paths.get("app/demo.class"));
        assertEquals("Magic byte 0", (byte) 0xCA, content[0]);
        assertEquals("Magic byte 1", (byte) 0xFE, content[1]);
        assertEquals("Magic byte 2", (byte) 0xBA, content[2]);
        assertEquals("Magic byte 3", (byte) 0xBE, content[3]);
        int minorVersion = (content[4] & 0xFF) << 8 | (content[5] & 0xFF);
        int majorVersion = (content[6] & 0xFF) << 8 | (content[7] & 0xFF);
        assertTrue("Major version >= 45", majorVersion >= 45);
        assertTrue("Minor version >= 0", minorVersion >= 0);
    }

    @Test
    public void asmClassReader() throws IOException {
        File file = new File("build/classes/compiler/Compiler.class");
        InputStream is = new FileInputStream(file);
        ClassReader cr = new ClassReader(is);
        ClassNode cn = new ClassNode();
        cr.accept(cn, ClassReader.EXPAND_FRAMES);
        assertNotNull("ClassNode should be non-null", cn);
        assertEquals("compiler/Compiler", cn.name);
        assertNotNull("Methods list should exist", cn.methods);
        assertFalse("Should have at least one method", cn.methods.isEmpty());
    }

    @Test
    public void compilerMethodsCount() throws IOException {
        File file = new File("build/classes/compiler/Compiler.class");
        InputStream is = new FileInputStream(file);
        ClassReader cr = new ClassReader(is);
        ClassNode cn = new ClassNode();
        cr.accept(cn, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        assertEquals("Compiler should have 5 methods", 5, cn.methods.size());
    }

    @Test
    public void compilerMethodNames() throws IOException {
        File file = new File("build/classes/compiler/Compiler.class");
        InputStream is = new FileInputStream(file);
        ClassReader cr = new ClassReader(is);
        ClassNode cn = new ClassNode();
        cr.accept(cn, ClassReader.SKIP_DEBUG);
        List<String> names = new ArrayList<>();
        for (MethodNode mn : cn.methods) {
            names.add(mn.name);
        }
        assertTrue(names.contains("compile"));
        assertTrue(names.contains("find"));
        assertTrue(names.contains("<init>"));
    }

    @Test
    public void compileWithNonExistentOutputDir() {
        List<File> list = new ArrayList<>();
        list.add(new File("app/demo.java"));
        Compiler.compile(list, "build/nonexistent");
        File classFile = new File("build/nonexistent/demo.class");
        assertTrue("Should create output dir and write class file", classFile.exists());
    }
}
