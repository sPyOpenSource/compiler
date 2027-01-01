
package jx.compiler;

import de.tu_darmstadt.informatik.rbg.hatlak.eltorito.impl.ElToritoConfig;
import de.tu_darmstadt.informatik.rbg.hatlak.iso9660.ConfigException;
import de.tu_darmstadt.informatik.rbg.hatlak.iso9660.ISO9660File;
import de.tu_darmstadt.informatik.rbg.hatlak.iso9660.ISO9660RootDirectory;
import de.tu_darmstadt.informatik.rbg.hatlak.iso9660.impl.CreateISO;
import de.tu_darmstadt.informatik.rbg.hatlak.iso9660.impl.ISO9660Config;
import de.tu_darmstadt.informatik.rbg.hatlak.iso9660.impl.ISOImageFileHandler;
import de.tu_darmstadt.informatik.rbg.hatlak.joliet.impl.JolietConfig;
import de.tu_darmstadt.informatik.rbg.hatlak.rockridge.impl.RockRidgeConfig;
import de.tu_darmstadt.informatik.rbg.mhartle.sabre.HandlerException;

import static jx.compspec.StartBuilder.getCompilerOptions;
import jx.compiler.persistent.*;
import jx.compiler.execenv.IOSystem;
import net.lingala.zip4j.ZipFile;

import java.io.*;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPOutputStream;


public class CompileNative {
    public static void main(String[] args) throws Exception {
	Msg.info("Native code compiler version 0.7.10-" + StaticCompiler.version());
	String libdir = "app/isodir/code";
	if (!libdir.endsWith("/")) libdir = libdir + "/";

	String jllname = libdir + "zero.jll";

	ArrayList jlns = new ArrayList();
        
	String jlnname = libdir + "zero.jln";
        
        CompilerOptions opts = getCompilerOptions(null, jlns, null, jlnname, jllname, "JC_CONFIG");
        //opts.setCodeType("arm");
        compile("zero", opts);
        
	jllname = libdir + "jdk.jll";
        jlnname = libdir + "jdk.jln";
        String[] neededLibs = new String[]{
            "zero"
        };
        for (String neededLib : neededLibs) {
            jlns.add(libdir + neededLib + ".jln");
        }
        opts = getCompilerOptions(null, jlns, null, jlnname, jllname, "JC_CONFIG");
	compile("jdk", opts);
        
	jllname = libdir + "init2.jll";
        jlnname = libdir + "init2.jln";
        neededLibs = new String[]{
            "zero", "jdk"
        };
        for (String neededLib : neededLibs) {
            jlns.add(libdir + neededLib + ".jln");
        }
        opts = getCompilerOptions(null, jlns, null, jlnname, jllname, "JC_CONFIG");
	compile("init2", opts);
        
        jllname = libdir + "wm.jll";
        jlnname = libdir + "wm.jln";
        neededLibs = new String[]{
            "zero", "jdk", "init2"
        };
        for (String neededLib : neededLibs) {
            jlns.add(libdir + neededLib + ".jln");
        }
        opts = getCompilerOptions(null, jlns, null, jlnname, jllname, "JC_CONFIG");
	compile("wm", opts);
        
        createISO();
    }

    final public static void compile(CompilerOptions opts) throws Exception {
        compile(null, opts);
    }

    public static void compile(String path, CompilerOptions opts) throws Exception {
	Msg.phase("Compiling domain", opts.getOutputFile());

	ExtendedDataOutputStream codeFile;
	ExtendedDataOutputStream tableOut;
	Msg.debug("native", "Compiling domain to " + opts.getOutputFile());
	Msg.debug("native", "Writing linker output to " + opts.getLinkerOutputFile());
	codeFile = new ExtendedDataOutputStream(opts.getOutputFile());
	tableOut = new ExtendedDataOutputStream(opts.getLinkerOutputFile());
	
	Msg.debug("native", "Reading domain classes from " + opts.getClassFile());

	String[] domClasses = new String[]{
            new URL("jar:https://github.com/sPyOpenSource/zero/raw/master/dist/Zero.jar!/").toString()
        };
        String[] libClasses = new String[0];
        if(path.endsWith("init2")){
            domClasses = new String[]{
                new URL("jar:https://github.com/sPyOpenSource/applications/raw/main/APP/dist/testOS.jar!/").toString(),
                new URL("jar:https://github.com/sPyOpenSource/applications/raw/main/FS/dist/testFS.jar!/").toString(),
                new URL("jar:https://github.com/sPyOpenSource/applications/raw/main/HCI/dist/testHCI.jar!/").toString(),
                new URL("jar:https://github.com/sPyOpenSource/applications/raw/main/NET/dist/testNET.jar!/").toString(),
                new URL("https://github.com/sPyOpenSource/applications/raw/main/APP/META").toString()
            };
            libClasses = new String[]{
                new URL("jar:https://github.com/sPyOpenSource/zero/raw/master/dist/Zero.jar!/").toString(), 
                new URL("jar:https://github.com/sPyOpenSource/os/raw/main/dist/OS.jar!/").toString(), 
                new URL("jar:https://github.com/sPyOpenSource/AIZero/raw/master/dist/AIZero.jar!/").toString(),
                new URL("jar:https://github.com/sPyOpenSource/applications/raw/main/ifOS/dist/ifOS.jar!/").toString()
            };
        } else if(path.endsWith("wm")){
            domClasses = new String[]{
                new URL("jar:https://github.com/sPyOpenSource/applications/raw/main/WM/dist/JavaWM.jar!/").toString(),
                new URL("https://github.com/sPyOpenSource/applications/raw/main/WM/META").toString()
            };
            libClasses = new String[]{
                new URL("jar:https://github.com/sPyOpenSource/AIZero/raw/master/dist/AIZero.jar!/").toString(),
                new URL("jar:https://github.com/sPyOpenSource/zero/raw/master/dist/Zero.jar!/").toString(),
                new URL("jar:https://github.com/sPyOpenSource/os/raw/main/dist/OS.jar!/").toString(),
                new URL("jar:https://github.com/sPyOpenSource/applications/raw/main/ifOS/dist/ifOS.jar!/").toString(),
                new URL("jar:https://github.com/sPyOpenSource/applications/raw/main/HCI/dist/testHCI.jar!/").toString(),
                new URL("jar:https://github.com/sPyOpenSource/applications/raw/main/APP/dist/testOS.jar!/").toString()
            };
        } else if(path.endsWith("jdk")){
            domClasses = new String[]{
                new URL("jar:https://github.com/sPyOpenSource/os/raw/main/dist/OS.jar!/").toString(),
                new URL("jar:https://github.com/sPyOpenSource/applications/raw/main/ifOS/dist/ifOS.jar!/").toString(),
                new URL("jar:https://github.com/sPyOpenSource/AIZero/raw/master/dist/AIZero.jar!/").toString(),
                new URL("https://github.com/sPyOpenSource/os/raw/main/META").toString()
            };
            libClasses = new String[]{
                new URL("jar:https://github.com/sPyOpenSource/zero/raw/master/dist/Zero.jar!/").toString()
            };
        }
        
        domClasses = new String[]{
            "../Zero/dist/Zero.jar",
            "../Zero/META"
        };
        libClasses = new String[0];
        if(path.endsWith("init2")){
            domClasses = new String[]{
                "../test/APP/dist/testOS.jar",
                "../test/FS/dist/testFS.jar",
                "../test/HCI/dist/testHCI.jar",
                "../test/NET/dist/testNET.jar",
                "../test/APP/META"
            };
            libClasses = new String[]{
                "../Zero/dist/Zero.jar", 
                "../OS/dist/OS.jar", 
                "../AIZero/dist/AIZero.jar",
                "../test/ifOS/dist/ifOS.jar"
            };
        } else if(path.endsWith("wm")){
            domClasses = new String[]{
                "../test/WM/dist/JavaWM.jar",
                //"../test/assets/dist/assets.jar",
                //"/Users/xuyi/Source/Java/lib/flatlaf-extras-1.0.jar",
                "../test/WM/META"
            };
            libClasses = new String[]{
                "../Zero/dist/Zero.jar",
                "../OS/dist/OS.jar",
                "../test/ifOS/dist/ifOS.jar",
                "../test/APP/dist/testOS.jar",
                "../test/HCI/dist/testHCI.jar",
                "../AIZero/dist/AIZero.jar"
            };
        } else if(path.endsWith("jdk")){
            domClasses = new String[]{
                "../OS/dist/OS.jar",
                "../test/ifOS/dist/ifOS.jar",
                "../AIZero/dist/AIZero.jar",
                "../OS/META"
            };
            libClasses = new String[]{
                "../Zero/dist/Zero.jar"
            };
        } else if(path.endsWith("compiler")){
            domClasses = new String[]{
                "../Compiler/dist/Compiler.jar",
                "V0191.jar",
                "nasm.jar",
                "compiler.jar",
                "../OS/META"
            };
            libClasses = new String[]{
                "../OS/dist/OS.jar",
                "../test/ifOS/dist/ifOS.jar",
                "../Zero/dist/Zero.jar",
                "../test/assets/dist/assets.jar",
                "../test/WM/dist/JavaWM.jar"
            };
        } else if(path.endsWith("qemu")){
            domClasses = new String[]{
                "../test/Simulator/dist/Simulator.jar",
                "../OS/META"
            };
            libClasses = new String[]{
                "../OS/dist/OS.jar",
                "../Zero/dist/Zero.jar",
                "../test/ifOS/dist/ifOS.jar",
                "../Compiler/dist/Compiler.jar",
                "../test/assets/dist/assets.jar",
                "../test/WM/dist/JavaWM.jar",
                "V0191.jar",
                "nasm.jar",
                "compiler.jar"
            };
        }
        
        ExtendedDataInputStream[] tableIn;
        ArrayList links = opts.getLibsLinkerInfo();
        if (links != null) {
           tableIn = new ExtendedDataInputStream[links.size()];
           for(int i = 0; i < links.size(); i++) {
	       Msg.debug("native", "Reading lib linkerinfo from " + links.get(i));
               tableIn[i] = new ExtendedDataInputStream(new BufferedInputStream(new FileInputStream((String)links.get(i))));
           }
        } else {
            tableIn = new ExtendedDataInputStream[0];
        }
    
        IOSystem io = new IOSystem() {
            private String path;
            @Override
            public OutputStream getOutputStream(String filename) throws IOException {
                return new FileOutputStream(path + "/" + filename);
            }
            @Override
            public void set(String path) {this.path = path;}
        };

        io.set("./app/ir");
        StaticCompiler compiler = new StaticCompiler(codeFile, tableOut,
                                 domClasses,
                                 libClasses, tableIn,
                                 opts, io);

        // release resources
        for (ExtendedDataInputStream table : tableIn)
            table.close();
        codeFile.close();
        tableOut.close();
	Msg.phaseDone();
    }
    
    static void createISO(){
        String file1 = "app/isodir/code/wm.jll";
        String file2 = "app/isodir/code/init2.jll";
        String file3 = "app/isodir/code/jdk.jll";
        String file4 = "app/isodir/code/zero.jll";
        String file5 = "app/isodir/code/realmode";
        String file6 = "app/isodir/code/boot.rc";
        String file7 = "app/isodir/code/std.keymap";
        String file8 = "app/isodir/code/default.fon";
        String file9 = "app/isodir/code/backgrnd.ppm";
        String file10 = "app/isodir/code/vision01.ppm";
        String file11 = "app/isodir/code/mouse.ppm";
        String file12 = "app/isodir/code/mouse.png";
        // The system sounds, made by test/WM/src/SoundPack.java
        String file13 = "app/isodir/code/javaos_startup.wav";
        String file14 = "app/isodir/code/javaos_shutdown.wav";
        String file15 = "app/isodir/code/javaos_click.wav";
        String file16 = "app/isodir/code/javaos_error.wav";
        String file17 = "app/isodir/code/javaos_notify.wav";
        
        final List<String> srcFiles = Arrays.asList(
                file1, file2, file3, file4, file5, file12, 
                file6, file7, file8, file9, file10, file11,
                file13, file14, file15, file16, file17);
	Msg.phase("Create ISO");

        try {
            ZipFile zipFile = new ZipFile("app/isodir/code/uncompressed.zip");
            for (String srcFile : srcFiles) {
                File fileToZip = new File(srcFile);
                zipFile.addFile(fileToZip);
                }
            FileInputStream fis = new FileInputStream("app/isodir/code/uncompressed.zip");
            FileOutputStream fos = new FileOutputStream("app/isodir/code.zip");
            GZIPOutputStream gzipOS = new GZIPOutputStream(fos);
            byte[] buffer = new byte[1024];
            int len;
            while((len = fis.read(buffer)) != -1){
                gzipOS.write(buffer, 0, len);
            }
            
            //close resources
            gzipOS.close();
            fos.close();
            fis.close();
            new File("app/isodir/code/uncompressed.zip").delete();
            
            File outfile = new File("ISOTest6.iso");
            
            // Directory hierarchy, starting from the root
            ISO9660RootDirectory.MOVED_DIRECTORIES_STORE_NAME = "rr_moved";
            ISO9660RootDirectory root = new ISO9660RootDirectory();
            ISO9660File f1 = new ISO9660File("app/isodir/code.zip");
            root.addFile(f1);
            ISO9660File f2 = new ISO9660File("app/isodir/jxcore");
            root.addFile(f2);
            ISO9660File f3 = new ISO9660File("app/isodir/boot/grub/grub.cfg");
            root.addFile(f3);

            // ISO9660 support
            Msg.info("ISO9660 support");
            ISO9660Config iso9660Config = new ISO9660Config();
            iso9660Config.setInterchangeLevel(1);
            iso9660Config.restrictDirDepthTo8(true);
            iso9660Config.setPublisher("X. Wang");
            iso9660Config.setVolumeID("JX");
            iso9660Config.setDataPreparer("X. Wang");

            RockRidgeConfig rrConfig = new RockRidgeConfig();
            File boot = new File("app/efi.img");
            ElToritoConfig elToritoConfig = new ElToritoConfig(boot, ElToritoConfig.BOOT_MEDIA_TYPE_2_88MEG_DISKETTE,
				ElToritoConfig.PLATFORM_ID_X86, "isoTest", 4,
				ElToritoConfig.LOAD_SEGMENT_7C0);

            // Joliet support
            Msg.info("Joliet support");
            JolietConfig jolietConfig = new JolietConfig();
            jolietConfig.setPublisher("X. Wang");
            jolietConfig.setVolumeID("JX");
            jolietConfig.setDataPreparer("X. Wang");

            Msg.info("Create ISO");
            ISOImageFileHandler streamHandler = new ISOImageFileHandler(outfile);
            CreateISO iso = new CreateISO(streamHandler, root);
            iso.process(iso9660Config, rrConfig, jolietConfig, elToritoConfig);
            Msg.info("Done. File is: " + outfile);
	    Msg.phaseDone();
        } catch (IOException | ConfigException | HandlerException ex){
	    Msg.error("ISO creation failed: " + ex.getMessage());
	    if (Msg.debugEnabled()) ex.printStackTrace();
        }
    }
}
