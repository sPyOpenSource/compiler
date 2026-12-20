package jx.compiler.backend;

import java.util.ArrayList;
import java.util.Enumeration;
import java.util.Collections;
import java.io.PrintStream;

import jx.compiler.execenv.*;
import jx.compiler.symbols.*;
import jx.zero.Debug;

/**
 * Parallel to this class there is a class 
 * nativeCode.Binarycode. 
 * In this version of the compiler, the second class 
 * is used as a mere container, while this class 
 * is used to assemble the binary code. 
 */

public final class BinaryCodeIA32 {
    private final boolean doAlignJumpTargets = false;

    // not private, so that javac can do inlining 
    // not accessed by any other classes (they are used as if they were private)
    private byte[] code;
    private int ip;

    // mapping from instruction addresses to bytecode
    ArrayList instructionTable = new ArrayList();
    int bcIndex, startIP;

    // native code array reallocation 
    private static final int INITSIZE  = 100; 
    private static final int CHUNKSIZE = 200;

    /** 
     * After compiling a method, symbolTable contains _all_ 
     * unresolved constants of the code. 
     * These include
     * - jump offsets of jumps inside the code
     * - invocations of functions 
     * - constant pool entries that should be stored to 
     *   allow the storing of compiled code between JVM invocations 
     * - actually all subclasses of nativecode.SymbolTableEntryBase
     */ 
    private ArrayList symbolTable;
  
    /** 
     * contains the native exception handlers
     */ 
    private final ArrayList exceptionHandlers;

    public BinaryCodeIA32() {
	code = new byte[INITSIZE];
	ip = 0;
	symbolTable = new ArrayList();
	exceptionHandlers = new ArrayList();
    }

    /** 
     * The methods in the frontend expect the compiled code
     * stored inside of a object of class nativecode.BinaryCode. 
     * Convert a object of preproc.BinaryCodePreproc into a object of 
     * nativecode.BinaryCode.
     * Note: Exceptionhandlers are not copied. 
     * @return 
     */
    public BinaryCode getOldBinaryCode() {
	Enumeration enume = Collections.enumeration(symbolTable); 
	ArrayList unresolvedEntries = new ArrayList(); 
	while(enume.hasMoreElements()) {
	    SymbolTableEntryBase entry = (SymbolTableEntryBase)enume.nextElement();
	    if (entry instanceof IntValueSTEntry intValueSTEntry) {
		intValueSTEntry.applyValue(code);
	    } else {
		unresolvedEntries.add(entry); 
	    }
	}
	symbolTable = unresolvedEntries;	

	return new BinaryCode(code, ip, symbolTable); 
    }

    public int getCurrentIP() { return ip; }

    public void realloc() {
	realloc(CHUNKSIZE); 
    }

    /** 
     * Realloc memory in the byte code array. 
     * After calling this method, there are at least 
     * 'requiredSpace' free bytes in the array. 
     * @param requiredSpace
     */ 
    public void realloc(int requiredSpace) {
	if (ip + requiredSpace > code.length) {
	    int newSize = code.length;

	    if (code.length > requiredSpace && code.length < 8000) {
		newSize += code.length;
	    } else {
		newSize += requiredSpace;
	    }
	    byte[] newCode = new byte[newSize];
            System.arraycopy(code, 0, newCode, 0, ip);
	    code = newCode;
	}
    }
    
    // ***** Code Generation ***** 
    
    /**
        SSE Float/Double Instructions

        Scalar single (float) instructions carry the F3 prefix, scalar double
        instructions the F2 prefix. Without the prefix the CPU executes the
        packed form, which works on four floats or two doubles.
     */
    private void sse(int prefix, int opcode, int reg, Opr rm) {
	realloc();
	if (prefix != 0) insertByte(prefix);
	insertByte(0x0F);
	insertByte(opcode);
	insertModRM(reg, rm);
    }

    /** register to register form with an explicit ModRM byte */
    private void sseRR(int prefix, int opcode, int reg, int rm) {
	realloc();
	if (prefix != 0) insertByte(prefix);
	insertByte(0x0F);
	insertByte(opcode);
	insertByte(0xC0 | ((reg & 7) << 3) | (rm & 7));
    }

    public void addss(RegFloat src, RegFloat des)   { sse(0xF3, 0x58, des.value, src); }
    public void addsd(RegDouble src, RegDouble des) { sse(0xF2, 0x58, des.value, src); }
    public void subss(RegFloat src, RegFloat des)   { sse(0xF3, 0x5C, des.value, src); }
    public void subsd(RegDouble src, RegDouble des) { sse(0xF2, 0x5C, des.value, src); }
    public void mulss(RegFloat src, RegFloat des)   { sse(0xF3, 0x59, des.value, src); }
    public void mulsd(RegDouble src, RegDouble des) { sse(0xF2, 0x59, des.value, src); }
    public void divss(RegFloat src, RegFloat des)   { sse(0xF3, 0x5E, des.value, src); }
    public void divsd(RegDouble src, RegDouble des) { sse(0xF2, 0x5E, des.value, src); }

    /** des = des % src, as Java defines it (truncating, like C fmod) */
    public void fremss(RegFloat src, RegFloat des)   { frem(src.value, des.value, false); }
    public void fremsd(RegDouble src, RegDouble des) { frem(src.value, des.value, true); }

    /**
       SSE has no remainder instruction, so this goes through the x87 unit:
       both values are stored below esp, loaded onto the x87 stack, and
       fprem runs until the C2 flag says the reduction is complete.
    */
    private void frem(int src, int des, boolean dbl) {
	final int size = dbl ? 8 : 4;          // bytes per value
	final int sw = 2 * size;               // offset of the x87 status word
	final int prefix = dbl ? 0xF2 : 0xF3;
	final int fldOp = dbl ? 0xDD : 0xD9;   // fld/fstp m64 or m32
	realloc();
	insertByte(0x83); insertByte(0xEC); insertByte(sw + 4);          // sub esp, sw+4
	// movs[sd] [esp+size], src
	insertByte(prefix); insertByte(0x0F); insertByte(0x11);
	insertByte(0x44 | ((src & 7) << 3)); insertByte(0x24); insertByte(size);
	// movs[sd] [esp], des
	insertByte(prefix); insertByte(0x0F); insertByte(0x11);
	insertByte(0x04 | ((des & 7) << 3)); insertByte(0x24);
	insertByte(fldOp); insertByte(0x44); insertByte(0x24); insertByte(size); // fld [esp+size]
	insertByte(fldOp); insertByte(0x04); insertByte(0x24);                   // fld [esp]
	insertByte(0xD9); insertByte(0xF8);                                      // l: fprem
	insertByte(0xDD); insertByte(0x7C); insertByte(0x24); insertByte(sw);    // fnstsw [esp+sw]
	insertByte(0xF6); insertByte(0x44); insertByte(0x24); insertByte(sw + 1); insertByte(0x04); // test byte [esp+sw+1], 4 (C2)
	insertByte(0x75); insertByte(-13);                                       // jnz l
	insertByte(0xDD); insertByte(0xD9);                                      // fstp st(1)
	insertByte(fldOp); insertByte(0x1C); insertByte(0x24);                   // fstp [esp]
	// movs[sd] des, [esp]
	insertByte(prefix); insertByte(0x0F); insertByte(0x10);
	insertByte(0x04 | ((des & 7) << 3)); insertByte(0x24);
	insertByte(0x83); insertByte(0xC4); insertByte(sw + 4);          // add esp, sw+4
    }

    /** reg = -reg; tmp is overwritten with the sign mask */
    public void negss(RegFloat reg, RegFloat tmp) {
	sseRR(0x66, 0x76, tmp.value, tmp.value);    // pcmpeqd tmp, tmp (all ones)
	realloc();
	insertByte(0x66); insertByte(0x0F); insertByte(0x72);
	insertByte(0xC0 | (6 << 3) | (tmp.value & 7)); insertByte(31); // pslld tmp, 31
	sseRR(0, 0x57, reg.value, tmp.value);       // xorps reg, tmp
    }

    public void negsd(RegDouble reg, RegDouble tmp) {
	sseRR(0x66, 0x76, tmp.value, tmp.value);    // pcmpeqd tmp, tmp
	realloc();
	insertByte(0x66); insertByte(0x0F); insertByte(0x73);
	insertByte(0xC0 | (6 << 3) | (tmp.value & 7)); insertByte(63); // psllq tmp, 63
	sseRR(0x66, 0x57, reg.value, tmp.value);    // xorpd reg, tmp
    }

    /** compares a with b and sets ZF, PF and CF (PF means unordered: a NaN) */
    public void ucomiss(RegFloat b, RegFloat a)   { sse(0, 0x2E, a.value, b); }
    public void ucomisd(RegDouble b, RegDouble a) { sse(0x66, 0x2E, a.value, b); }

    /**
       After ucomis[sd]: result = -1, 0 or 1 like fcmp/dcmp; nanValue is what
       a NaN operand gives (-1 for fcmpl/dcmpl, 1 for fcmpg/dcmpg).
       mov does not change the flags, so they can be tested one after another.
    */
    public void floatCompareResult(Reg result, int nanValue) {
	final int r = result.value & 7;
	realloc();
	insertByte(0xB8 + r); insertConst4(nanValue);  // mov r, nan
	insertByte(0x7A); insertByte(19);              // jp end
	insertByte(0xB8 + r); insertConst4(-1);        // mov r, -1
	insertByte(0x72); insertByte(12);              // jb end
	insertByte(0xB8 + r); insertConst4(1);         // mov r, 1
	insertByte(0x77); insertByte(5);               // ja end
	insertByte(0xB8 + r); insertConst4(0);         // mov r, 0
    }                                              // end:

    public void cvtsd2ss(RegDouble src, RegFloat des) { sse(0xF2, 0x5A, des.value, src); }
    public void cvtss2sd(RegFloat src, RegDouble des) { sse(0xF3, 0x5A, des.value, src); }
    public void cvtsi2sd(Reg src, RegDouble des)      { sse(0xF2, 0x2A, des.value, src); }
    public void cvtsi2ss(Reg src, RegFloat des)       { sse(0xF3, 0x2A, des.value, src); }

    /*
       long <-> float/double go through the x87 unit, which loads and stores
       64 bit integers. The value is passed through 8 bytes below esp.
    */

    private void bytes(int... values) {
	realloc();
	for (int v : values) insertByte(v);
    }

    /** des = (float) src or (double) src */
    public void long2float(Reg64 src, RegFloat des)  { long2real(src, des.value, false); }
    public void long2double(Reg64 src, RegDouble des) { long2real(src, des.value, true); }

    private void long2real(Reg64 src, int xmm, boolean dbl) {
	bytes(0x50 + (src.high.value & 7));          // push high
	bytes(0x50 + (src.low.value & 7));           // push low
	bytes(0xDF, 0x2C, 0x24);                     // fild qword [esp]
	if (dbl) {
	    bytes(0xDD, 0x1C, 0x24);                 // fstp qword [esp]
	    bytes(0xF2, 0x0F, 0x10, 0x04 | ((xmm & 7) << 3), 0x24); // movsd xmm, [esp]
	} else {
	    bytes(0xD9, 0x1C, 0x24);                 // fstp dword [esp]
	    bytes(0xF3, 0x0F, 0x10, 0x04 | ((xmm & 7) << 3), 0x24); // movss xmm, [esp]
	}
	bytes(0x83, 0xC4, 0x08);                     // add esp, 8
    }

    /** des = (long) src, as Java defines it: truncating, NaN gives 0, too large values saturate */
    public void float2long(RegFloat src, Reg64 des)  { real2long(src.value, des, false); }
    public void double2long(RegDouble src, Reg64 des) { real2long(src.value, des, true); }

    private void real2long(int xmm, Reg64 des, boolean dbl) {
	final int lo = des.low.value & 7;
	final int hi = des.high.value & 7;
	final int p = dbl ? 1 : 0;                   // the 66 prefix of the double forms

	bytes(0x83, 0xEC, 0x08);                     // sub esp, 8
	if (dbl) {
	    bytes(0xF2, 0x0F, 0x11, 0x04 | ((xmm & 7) << 3), 0x24); // movsd [esp], xmm
	    bytes(0xDD, 0x04, 0x24);                 // fld qword [esp]
	} else {
	    bytes(0xF3, 0x0F, 0x11, 0x04 | ((xmm & 7) << 3), 0x24); // movss [esp], xmm
	    bytes(0xD9, 0x04, 0x24);                 // fld dword [esp]
	}
	bytes(0xDD, 0x0C, 0x24);                     // fisttp qword [esp] (truncates, SSE3)
	bytes(0x58 + lo);                            // pop low
	bytes(0x58 + hi);                            // pop high

	// 0x8000000000000000 means NaN or out of range (or exactly -2^63, which stays)
	final int nanPart = 5 + 5;                                   // mov lo,0; mov hi,0
	final int signPart = (3 + p) + 3 + 5 + 2 + 1 + 2;            // movmsk, and, mov, add, dec, jmp
	final int checkNaN = (3 + p) + 2;                            // ucomis, jp
	bytes(0x81, 0xF8 | hi); insertConst4(0x80000000);           // cmp hi, 0x80000000
	bytes(0x75, 2 + 2 + checkNaN + signPart + nanPart);         // jne end
	bytes(0x85, 0xC0 | (lo << 3) | lo);                         // test lo, lo
	bytes(0x75, checkNaN + signPart + nanPart);                 // jne end
	sseRR(dbl ? 0x66 : 0, 0x2E, xmm, xmm);                       // ucomis[sd] x, x
	bytes(0x7A, signPart);                                       // jp nan
	sseRR(dbl ? 0x66 : 0, 0x50, lo, xmm);                        // movmskp[sd] lo, x (bit 0 = sign)
	bytes(0x83, 0xE0 | lo, 1);                                   // and lo, 1
	bytes(0xB8 + hi); insertConst4(0x7fffffff);                 // mov hi, 0x7fffffff
	bytes(0x01, 0xC0 | (lo << 3) | hi);                         // add hi, lo: 0x7fffffff or 0x80000000
	bytes(0x48 + lo);                                            // dec lo: 0xffffffff or 0
	bytes(0xEB, nanPart);                                        // jmp end
	bytes(0xB8 + lo); insertConst4(0);                          // nan: mov lo, 0
	bytes(0xB8 + hi); insertConst4(0);                          //      mov hi, 0
    }                                                                // end:

    /** float to int as Java defines it: truncating, NaN gives 0, too large values saturate */
    public void f2i(RegFloat src, Reg des)  { toInt(src.value, des, false); }
    public void d2i(RegDouble src, Reg des) { toInt(src.value, des, true); }

    private void toInt(int x, Reg des, boolean dbl) {
	final int r = des.value & 7;
	sseRR(dbl ? 0xF2 : 0xF3, 0x2C, r, x);             // cvtts[sd]2si r, x
	realloc();
	// 0x80000000 means NaN or out of range (or exactly -2^31, which stays)
	insertByte(0x81); insertByte(0xC0 | (7 << 3) | r); insertConst4(0x80000000); // cmp r, 0x80000000
	final int p = dbl ? 1 : 0;                         // the 66 prefix of the double forms
	insertByte(0x75); insertByte(22 + 2 * p);          // jne end
	sseRR(dbl ? 0x66 : 0, 0x2E, x, x);                 // ucomis[sd] x, x
	realloc();
	insertByte(0xB8 + r); insertConst4(0);             // mov r, 0
	insertByte(0x7A); insertByte(12 + p);              // jp end (NaN)
	sseRR(dbl ? 0x66 : 0, 0x50, r, x);                 // movmskp[sd] r, x (bit 0 = sign)
	realloc();
	insertByte(0x83); insertByte(0xE0 | r); insertByte(1);          // and r, 1
	insertByte(0x81); insertByte(0xC0 | r); insertConst4(0x7fffffff); // add r, 0x7fffffff
    }                                                      // end:

    public void movss(Opr src, RegFloat des) {
	realloc();
	insertByte(0xF3);
	insertByte(0x0F);
	insertByte(0x10);
	insertModRM(des.value, src);
    }

    public void movss(RegFloat src, Ref des) {
	realloc();
	insertByte(0xF3);
	insertByte(0x0F);
	insertByte(0x11);
	insertModRM(src.value, des);
    }

    public void movd(Reg src, RegFloat des) {
	realloc();
	insertByte(0x66);
	insertByte(0x0F);
	insertByte(0x6E);
	insertModRM(des.value, src);
    }

    public void movd(RegFloat src, Reg des) {
	realloc();
	insertByte(0x66);
	insertByte(0x0F);
	insertByte(0x7E);
	insertModRM(src.value, des);
    }

    public void movd(Reg src, RegDouble des) {
	realloc();
	insertByte(0x66);
	insertByte(0x0F);
	insertByte(0x6E);
	insertModRM(des.value, src);
    }

    public void movsd(Opr src, RegDouble des) {
	realloc();
	insertByte(0xF2);
	insertByte(0x0F);
	insertByte(0x10);
	insertModRM(des.value, src);
    }

    public void movsd(RegDouble src, Ref des) {
	realloc();
	insertByte(0xF2);
	insertByte(0x0F);
	insertByte(0x11);
	insertModRM(src.value, des);
    }

    /**
        Insert a single byte
    */ 
    void insertByte(int value) {
	code[ip++] = (byte)value;
    }

    void insertByte(SymbolTableEntryBase entry) {
	realloc();
	// size is always 1 bytes
	entry.initNCIndex(ip, 1);
	symbolTable.add(entry);
	ip += 1;
    }

    void insertBytes(int a, int b) {
	code[ip++] = (byte)a;
	code[ip++] = (byte)b;
    }

    /**
       Insert ModRM and SIB byte 
    */
    private void insertModRM(int reg, Opr rm) {
	reg = reg & 0x07;
	rm.value  = rm.value & 0x07;
	if (rm.tag == Opr.REF) {
	    Ref ref = (Ref)rm;
	    if (ref.sym_disp != null) {
		insertByte(0x80 | (reg << 3) | ref.value);
		if (ref.value == 4) insertByte(0x24);
		insertConst4(ref.sym_disp);
		return;
	    }
	    if (ref.disp == 0) {
		if (ref.hasIndex) {
		    insertByte(0x04 | (reg << 3));
		    insertByte(ref.sib);
		} else {
		    insertByte((reg << 3) | ref.value);
		    if (ref.value == 4) insertByte(0x24);
		}
	    } else if (is8BitValue(ref.disp)) { 
		if (ref.hasIndex) {
		    insertByte(0x44 | (reg << 3));
		    insertByte(ref.sib);
		} else {
		    insertByte(0x40 | (reg << 3) | ref.value);
		    if (ref.value == 4) insertByte(0x24);
		}
		insertByte((byte)ref.disp);
	    } else {
		if (ref.hasIndex) {
		    insertByte(0x84 | (reg << 3));
		    insertByte(ref.sib);
		} else {		    
		    insertByte(0x80 | (reg << 3) | ref.value);
		    if (ref.value == 4) insertByte(0x24);
		}
		insertConst4(ref.disp);
	    }
	    return;
	}
	insertByte(0xc0 | (reg<<3) | rm.value);
    }	
	
    private void insertModRM(Reg reg, Opr rm) {
	insertModRM(reg.value, rm);
    }

    /**
     * Insert call near indirect (reg/mem) (2 clks)
     * @param opr
     */
    public void call(Opr opr) {
	realloc();
	insertByte(0xff);
	insertModRM(2, opr);
    }

    /**
     * Insert call near (Symbol) (1 clks)
     * @param entry
     */
    public void call(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0xe8); 
	entry.initNCIndexRelative(ip, 4, ip + 4);  // size is always 4 bytes 
	symbolTable.add(entry); 
	ip += 4;
    }

    /**
     * Convert byte to word (3 clks) + (.. clks)
     */
    public void cbw() {
	realloc();
	insertByte(0x66);
	insertByte(0x98);
    }

    /**
     * Convert double to quad word (2 clks)
     * 
     * fill edx with sign bit of eax
     */
    public void cdq() {
	realloc();
	insertByte(0x99);
    }

    /**
     * Convert word to double word (3 clks)
     * fill dx with sign bit of ax
     */
    public void cwde() {
	realloc();
	insertByte(0x98);
    }

    /**
       Convert word to double (2 clks)
       fill dx with sign bit of ax
    */
    public void cwd() {
	realloc();
	insertByte(0x66);
	insertByte(0x99);
    }


    /**
       Insert return
    */
    public void ret() {
	realloc();
        insertByte(0xc3);
    }

    /**
       clear interrupt flag (7 clks)
    */
    public void cli() { 
	realloc();
	insertByte(0xfa);
    }

    /**
     * decrement byte value by 1 (1/3 clks)
     * @param opr
     */
    public void decb(Opr opr) {
	realloc();
	insertByte(0xfe);
	insertModRM(1,opr);
    }

    /**
     * decrement long value by 1 (1/3 clks)
     * @param ref
     */
    public void decl(Ref ref) {
	realloc();
	insertByte(0xff);
	insertModRM(1, ref);
    }

    /** 
     * decrement register by 1 (1 clks)
     * @param reg
     */
    public void decl(Reg reg) {
	realloc();
	insertByte(0x48 + reg.value);
    }

    /**
     * Insert a pushl(reg)
     * @param reg
     */
    public void pushl(Reg reg) {
	realloc();
	insertByte(0x50 + reg.value);
    }

    public void pushl(Ref ref) {
	realloc();
        insertByte(0xff);
        insertModRM(6, ref);
    }

    public void pushl(int immd) {
	realloc();
        insertByte(0x68);
        insertConst4(immd);
    }

    public void pushl(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0x68);
	insertConst4(entry);
    }
	
    public void pushfl() { 
	realloc();
        insertByte(0x9c);
    }

    /**
       push all general registers
       (eax,ecx,edx,ebx,esp,ebp,esi,edi) 
       (5 clks)
    */
    public void pushal() {
	realloc();
        insertByte(0x60);
    }

    /** 
     * Insert a popl(reg)
     * @param reg
     */
    public void popl(Reg reg) {
	realloc();
	insertByte(0x58+reg.value);
    }

    /**
       pop stack into eflags register (4 clks)
    */
    public void popfl() { 
	realloc();
        insertByte(0x9d);
    }

    /**
       pop all general register
    */
    public void popal() {
	realloc();
        insertByte(0x61);
    }

  /** 
      lock prefix
  */
  public void lock() {
    insertByte(0xf0);
  }

  /**
     rep prefix
  */
  public void repz() {
    insertByte(0xf3);
  }


    /** 
     * spinlocks
     * @param lock
     */
  public void spin_lock(Ref lock) {
    realloc();
    lock();decb(lock);
    js(2);
    jmp(9);
    cmpb(0,lock);
    repz();nop();
    insertByte(0x7e);insertByte(0xf9);
    insertByte(0xeb);insertByte(0xf0);
  }

  public void spin_unlock(Ref lock) {
    movb(1,lock);
  }

    /**
     * Integer Subtraction
     * @param src
     * @param des
     */
    public void subl(Opr src, Reg des) {
	realloc();
	insertByte(0x2b);
	insertModRM(des, src);
    }

    public void subl(Reg src, Ref des) {
	realloc();
	insertByte(0x29);
	insertModRM(src, des);
    }

    public void subl(int immd, Opr des) {
	realloc();
	if ((des.tag == Opr.REG) && (des.value == 0)) {
	    insertByte(0x2D);
	    insertConst4(immd);
	} else if (is8BitValue(immd)) { /* FIXME */
	    insertByte(0x83);
	    insertModRM(5, des);
	    insertByte(immd);	    
	} else {
	    insertByte(0x81);
	    insertModRM(5, des);
	    insertConst4(immd);
	}
    }

    public void subl(SymbolTableEntryBase entry, Opr des) {
	realloc();
	if ((des.tag == Opr.REG) && (des.value == 0)) {
	    insertByte(0x2D);
	    insertConst4(entry);
	    /* FIXME: no 8 bit support yet 
	       } else if (is8BitValue(immd)) {
	       insertByte(0x83);
	       insertModRM(5,des);
	       insertByte(immd);
	    */
	} else {
	    insertByte(0x81);
	    insertModRM(5, des);
	    insertConst4(entry);
	}
    }

    /**
     * Integer Subtraction with Borrow
     * @param src
     * @param des
     */
    public void sbbl(Opr src, Reg des) {
	realloc();
	insertByte(0x1B);
	insertModRM(des, src);
    }

    public void sbbl(Reg src, Ref des) {
	realloc();
	insertByte(0x19);
	insertModRM(src, des);
    }

    /**
       Integer Unsigned Multiplication of eax  (10 clk)
    */
    public void mull(Opr src) {
	realloc();
	insertByte(0xF7);
	insertModRM(4, src);
    }

    /**
       Integer Signed Multiplication (10 clk)
    */
    public void imull(Opr src, Reg des) {
	realloc();
	insertByte(0x0f); 
	insertByte(0xaf);
	insertModRM(des, src);
    }

    /* imull(Reg src, Ref des) no x86-code */
    public void imull(int immd, Reg des) {
	realloc();
	if (is8BitValue(immd)) {
	    insertByte(0x6b);
	    insertModRM(des, des);
	    insertByte(immd);
	} else {
	    insertByte(0x69);
	    insertModRM(des, des);
	    insertConst4(immd);
	}
    }

    public void imull(int immd, Opr src, Reg des) {
	realloc();
	if (is8BitValue(immd)) {
	    insertByte(0x6b);
	    insertModRM(des, src);
	    insertByte(immd);
	} else {
	    insertByte(0x69);
	    insertModRM(des, src);
	    insertConst4(immd);
	}
    }

    public void imull(SymbolTableEntryBase entry, Reg des) {
	realloc();
	insertByte(0x69);
	insertModRM(des, des);
	insertConst4(entry);
    }

    /**
       increment by 1 (1/3 clks)
    */
    public void incb(Opr opr) {
	realloc();
	insertByte(0xfe);
	insertModRM(0, opr);
    }

    /** 
       increment by 1 (1/3 clks)
    */
    public void incl(Ref ref) {
	realloc();
	insertByte(0xff);
	insertModRM(0, ref);
    }

    /**
       increment register by 1 (1 clks)
    */
    public void incl(Reg reg) {
	realloc();
	insertByte(0x40 + reg.value);
    }


    /** 
	lea Load Effective Address (1 clk)
    */
    public void lea(Opr opr, Reg reg) {
	realloc();
	insertByte(0x8D);
	insertModRM(reg, opr);
    }

    /**
       SHL/SAL Shift left (1/3 clks)
    */
    public void shll(int immd, Opr des) {
	realloc();
	if (immd == 1) {
	    insertByte(0xd1);
	    insertModRM(4, des);
	} else {
	    insertByte(0xc1);
	    insertModRM(4, des);
	    insertByte(immd);
	}
    }

    /**
       SHL/SAL Shift left by %cl (4 clks)
    */
    public void shll(Opr des) {
	realloc();
	insertByte(0xd3);
	insertModRM(4, des);
    }


    /**
       SHLD Double Precision Shift left (4 clks)
    */
    public void shld(int immd, Reg low, Opr des) {
	realloc();	
	insertByte(0x0F);
	insertByte(0xA4);
	insertModRM(low, des);
	insertByte(immd);
    }

    /**
       SHLD Double Precision Shift left by %cl (4/5 clks)
    */
    public void shld(Reg low, Opr des) {
	realloc();
	insertByte(0x0F);
	insertByte(0xA5);
	insertModRM(low, des);
    }  

    /**
       SHR Shift right (1/3 clks)
    */
    public void shrl(int immd, Opr des) {
	realloc();
	if (immd == 1) {
	    insertByte(0xd1);
	    insertModRM(5, des);
	} else {
	    insertByte(0xc1);
	    insertModRM(5, des);
	    insertByte(immd);
	}
    }
    public void shrl(SymbolTableEntryBase entry, Opr des) {
	realloc();
	insertByte(0xc1);
	insertModRM(5, des);
	insertByte(entry);
    }

   /**
       SHL/SAL Shift left by %cl (4 clks)
    */
    public void shrl(Opr des) {
	realloc();
	insertByte(0xd3);
	insertModRM(5, des);
    }

    /**
       SAR Shift right (signed) (1/3 clks)
    */
    public void sarl(int immd, Opr des) {
	realloc();
	if (immd == 1) {
	    insertByte(0xd1);
	    insertModRM(7, des);
	} else {
	    insertByte(0xc1);
	    insertModRM(7, des);
	    insertByte(immd);
	}
    }

    /**
       SAR Shift right by %cl (signed) (4 clks)
    */
    public void sarl(Opr des) {
	realloc();
	insertByte(0xd3);
	insertModRM(7, des);
    }

    /**
       DIV Signed Divide
    */
    public void idivl(Opr src) {
	realloc();
	insertByte(0xf7);
	insertModRM(7, src);
    }

    /**
       DIV Unsigned Divide
    */
    public void divl(Opr src) {
	realloc();
	insertByte(0xf7);
	insertModRM(6, src);
    }

    /**
       Add
    */
    public void addl(Opr src, Reg des) {
	realloc();
	insertByte(0x03); 
	insertModRM(des, src);
    }

    public void addl(Reg src, Ref des) {
	realloc();
	insertByte(0x01);
	insertModRM(src, des);
    }
    
    public void addl(int immd, Opr des) {
	realloc();
	if ((des.tag == Opr.REG) && (immd == 1)) {
	    insertByte(0x40 + des.value);
	} else if ((des.tag == Opr.REG) && (des.value == 0)) {
	    insertByte(0x05);
	    insertConst4(immd);
	} else if (is8BitValue(immd)) { 
	    insertByte(0x83);
	    insertModRM(0, des);
	    insertByte(immd);	    
	} else {
	    insertByte(0x81);
	    insertModRM(0, des);
	    insertConst4(immd);
	}
    }

    public void addl(SymbolTableEntryBase entry, Opr des) {
	realloc();
	if ((des.tag == Opr.REG)&&(des.value == 0)) {
	    insertByte(0x05);
	    insertConst4(entry);
	} else {
	    insertByte(0x81);
	    insertModRM(0, des);
	    insertConst4(entry);
	}
    }
    
    public void addsd(Opr src, Reg des){     
    }
  
    public void addsd(){
    }
   
    public void addsd(SymbolTableEntryBase entry, Opr des){
    }
    
    /**
       And (1/3 clks)
    */
    public void andl(Opr src, Reg des) {
	realloc();
	insertByte(0x23); 
	insertModRM(des, src);
    }

    public void andl(Reg src, Ref des) {
	realloc();
	insertByte(0x21);
	insertModRM(src, des);
    }
    
    public void andl(int immd,Opr des) {
	realloc();
	if ((des.tag == Opr.REG) && (des.value == 0)) {
	    insertByte(0x25);
	    insertConst4(immd);
	} else {
	    insertByte(0x81);
	    insertModRM(4, des);
	    insertConst4(immd);
	}
    }

    public void andl(SymbolTableEntryBase entry, Opr des) {
	realloc();
	if ((des.tag == Opr.REG) && (des.value == 0)) {
	    insertByte(0x25);
	    insertConst4(entry);
	} else {
	    insertByte(0x81);
	    insertModRM(4, des);
	    insertConst4(entry);
	}
    }

    /**
       Or (1/3 clks)
    */
    public void orl(Opr src, Reg des) {
	realloc();
	insertByte(0x0b); 
	insertModRM(des, src);
    }

    public void orl(Reg src, Ref des) {
	realloc();
	insertByte(0x09);
	insertModRM(src, des);
    }
    
    public void orl(int immd, Opr des) {
	realloc();
	if ((des.tag == Opr.REG) && (des.value == 0)) {
	    insertByte(0x0d);
	    insertConst4(immd);
	} else {
	    insertByte(0x81);
	    insertModRM(1, des);
	    insertConst4(immd);
	}
    }

    public void orl(SymbolTableEntryBase entry, Opr des) {
	realloc();
	if ((des.tag == Opr.REG) && (des.value == 0)) {
	    insertByte(0x0d);
	    insertConst4(entry);
	} else {
	    insertByte(0x81);
	    insertModRM(1, des);
	    insertConst4(entry);
	}
    }
    
    /**
       Xor (1/3 clks)
    */
    public void xorl(Opr src, Reg des) {
	realloc();
	insertByte(0x33); 
	insertModRM(des, src);
    }

    public void xorl(Reg src, Ref des) {
	realloc();
	insertByte(0x31);
	insertModRM(src, des);
    }
    
    public void xorl(int immd, Opr des) {
	realloc();
	if ((des.tag == Opr.REG) && (des.value == 0)) {
	    insertByte(0x35);
	    insertConst4(immd);
	} else {
	    insertByte(0x81);
	    insertModRM(6, des);
	    insertConst4(immd);
	}
    }

    public void xorl(SymbolTableEntryBase entry, Opr des) {
	realloc();
	if ((des.tag == Opr.REG) && (des.value == 0)) {
	    insertByte(0x35);
	    insertConst4(entry);
	} else {
	    insertByte(0x81);
	    insertModRM(6, des);
	    insertConst4(entry);
	}
    }

    /**
       Not (1/3 clks)
    */
    public void notl(Opr opr) {
	realloc();
	insertByte(0xf7);
	insertModRM(2, opr);
    }

    /**
       Neg (1/3 clks)
    */
    public void negl(Opr opr) {
	realloc();
	insertByte(0xf7);
	insertModRM(3, opr);
    }

    /**
       Add with Carry
    */
    public void adcl(Opr src, Reg des) {
	realloc();
	insertByte(0x13); 
	insertModRM(des, src);
    }

    public void adcl(Reg src, Ref des) {
	realloc();
	insertByte(0x11);
	insertModRM(src, des);
    }

    public void adcl(int immd, Opr des) {
	realloc();
	if (is8BitValue(immd) && immd > 0) {
	    if ((des.tag == Opr.REG) && (des.value == 0)) {
		insertByte(0x14);
		insertByte(immd);
	    } else {
		insertByte(0x80);
		insertModRM(2, des);
		insertByte(immd);
	    }
	} else {
	    if ((des.tag == Opr.REG) && (des.value == 0)) {
		insertByte(0x15);
		insertConst4(immd);
	    } else if (is8BitValue(immd)) {
		insertByte(0x83);
		insertModRM(2, des);
		insertByte(immd);
	    } else {
		insertByte(0x81);
		insertModRM(2, des);
		insertConst4(immd);
	    }
	}
    }

    /**
       Compare Two Operands
    */
    public void cmpb(int immd, Opr des) {
	realloc();
	if ((des.tag == Opr.REG) && (des.value == 0)) {
	    insertByte(0x3C);
	    insertByte(immd);
	} else {
	    insertByte(0x80);
	    insertModRM(7, des);
	    insertByte(immd);
	}
    } 

    public void cmpl(Opr src, Reg des) {
	realloc();
	insertByte(0x3B);
	insertModRM(des, src);
    }

    public void cmpl(Reg src, Ref des) {
	realloc();
	insertByte(0x39);
	insertModRM(src, des);
    }

    public void cmpl(int immd, Opr des) {
	realloc();
	if ((des.tag==Opr.REG) && (des.value==0)) {
	    insertByte(0x3D);
	    insertConst4(immd);
	} else if (is8BitValue(immd)) { /* FIXME */
	    insertByte(0x83);
	    insertModRM(7,des);
	    insertByte(immd);	    
	} else {
	    insertByte(0x81);
	    insertModRM(7,des);
	    insertConst4(immd);
	}
    }
    
    public void cmpl(SymbolTableEntryBase entry,Opr des) {
	realloc();
	if ((des.tag==Opr.REG) && (des.value==0)) {
	    insertByte(0x3D);
	    insertConst4(entry);
	} else {
	    insertByte(0x81);
	    insertModRM(7,des);
	    insertConst4(entry);
	}
    }

    /**
       Compare and Exchange (6 clks)
    */
    public void cmpxchg(Reg eax, Reg src, Opr des) {
	realloc();
	if (eax.value!=0) throw new Error("wrong Register");
	insertByte(0x0F);
	insertByte(0xB1);
	insertModRM(src, des);
    }

    public void sete(Opr des) {
	realloc();
	insertByte(0x0f);
	insertByte(0x94);
	insertModRM(0,des);
    }

    public void setne(Opr des) {
	realloc();
	insertByte(0x0f);
	insertByte(0x95);
	insertModRM(0,des);
    }

    public void intr(int nr) {
	realloc();
	insertByte(0xCD);
	insertByte(nr);
    }

    /**
       Jump short/near if equal
    */
    public void je(int rel) {
	realloc();
	if (is8BitValue(rel)) {
	    insertByte(0x74);
	    insertByte(rel);
	} else {
	    insertByte(0x0F);
	    insertByte(0x84);
	    insertConst4(rel);
	}
    }

    public void je(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0x0f);
	insertByte(0x84);
	insertConst4(entry);
	makeRelative(entry);
    }

    /**
       Jump short/near if not equal
    */
    public void jne(int rel) {
	realloc();
	if (is8BitValue(rel)) {
	    insertByte(0x75);
	    insertByte(rel);
	} else {
	    insertByte(0x0F);
	    insertByte(0x85);
	    insertConst4(rel);
	}
    }

    public void jne(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0x0f);
	insertByte(0x85);
	insertConst4(entry);
	makeRelative(entry);
    }

    public void jnae(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0x0f);
	insertByte(0x82);
	insertConst4(entry);
	makeRelative(entry);
    }

    /**
       Jump short/near if less
    */
    public void jl(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0x0f);
	insertByte(0x8c);
	insertConst4(entry);
	makeRelative(entry);
    }   
    
    /**
       Jump short/near if greater or equal
    */
    public void jge(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0x0f);
	insertByte(0x8d);
	insertConst4(entry);
	makeRelative(entry);
    }
    
    /**
       Jump short/near if greater
    */
    public void jg(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0x0f);
	insertByte(0x8f);
	insertConst4(entry);
	makeRelative(entry);
    }   

    /**
       Jump short/near if less or equal
    */
    public void jle(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0x0f);
	insertByte(0x8e);
	insertConst4(entry);
	makeRelative(entry);
    }

    /**
       Jump short/near if unsigned greater
    */
    public void ja(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0x0f);
	insertByte(0x87);
	insertConst4(entry);
	makeRelative(entry);
    }  

    /**
       Jump short/near if unsigned greater or equal
    */
    public void jae(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0x0f);
	insertByte(0x83);
	insertConst4(entry);
	makeRelative(entry);
    }

    /**
       Jump short/near if sign
    */
    public void js(int rel) {
	realloc();
	if (is8BitValue(rel)) {
	    insertByte(0x78);
	    insertByte(rel);
	} else {
	    insertByte(0x0F);
	    insertByte(0x88);
	    insertConst4(rel);
	}
    }
  
    /**
       Jump short/near 
    */
    public void jmp(int rel) {
	realloc();
	if (is8BitValue(rel)) {
	    /* short */
	    insertByte(0xEB);
	    insertByte(rel);
	} else {
	    /* near */
	    insertByte(0xE9);
	    insertConst4(rel);
	}
    }

    public void jmp(Opr des) {
	realloc();
	insertByte(0xff);
	insertModRM(4,des);
    }

    public void jmp(SymbolTableEntryBase entry) {
	realloc();
	insertByte(0xE9);
	insertConst4(entry);
	makeRelative(entry);
    }

    public void jmp(Reg index, SymbolTableEntryBase[] tables) {
	UnresolvedJump tableStart = new UnresolvedJump();
	realloc(50 + tables.length * 4);

	insertByte(0xff);
	insertByte(0x24);
	insertByte(0x85 | (index.value<<3));
	insertConst4(tableStart);

	addJumpTarget(tableStart);
        for (SymbolTableEntryBase table : tables) {
            insertConst4(table);
        }
    }

    /**
       Move 8 Bit Data
    */
    public void movb(Opr src, Reg des) {
	realloc();
	insertByte(0x8A);
	insertModRM(des,src);
    }

    public void movb(Reg src,Ref des) {
	realloc();
	insertByte(0x88);
	insertModRM(src,des);	
    }

    public void movb(int immd, Opr des) {
	realloc();
	if (des.tag==Opr.REG) {
	    insertByte(0xb0 + des.value);
	    insertByte(immd);
	} else {
	    insertByte(0xc6);
	    insertModRM(0,des);
	    insertByte(immd);
	}
    }
	    
    /** 
	Move 16 Bit Data
    */
    public void movw(Opr src,Reg des) {
	realloc();
	insertByte(0x66);
	insertByte(0x8b);
	insertModRM(des,src);	
    }

    public void movw(Reg src,Ref des) {
	realloc();
	insertByte(0x66);
	insertByte(0x89);
	insertModRM(src,des);	
    }

    /**
       Move 32 Bit Data
    */
    public void movl(Opr src,Reg des) {
	realloc();
	insertByte(0x8b);
	insertModRM(des,src);
    }

    public void movl(Reg src,Ref des) {
	realloc();
	insertByte(0x89);
	insertModRM(src,des);
    }

    public void movl(int immd, Opr des) {
	realloc();
	if (des.tag==Opr.REG) {
	    insertByte(0xb8 + des.value);
	    insertConst4(immd);
	} else {
	    insertByte(0xc7);
	    insertModRM(0,des);
	    insertConst4(immd);
	}
    }

    public void movl(SymbolTableEntryBase entry, Opr des) {
	realloc();
	if (des.tag==Opr.REG) {
	    insertByte(0xb8 + des.value);
	    insertConst4(entry);
	} else {
	    insertByte(0xc7);
	    insertModRM(0,des);
	    insertConst4(entry);
	}
    }

    /**
       Move with Zero-Extend (short) (3 clks)
    */
    public void movzwl(Opr src,Reg des) {
	realloc();
	insertByte(0x0f);
	insertByte(0xb7);
	insertModRM(des,src);
    }

    /**
       move with Zero-Extend (byte) (3 clks)
    */
    public void movzbl(Opr src,Reg des) {
	realloc();
	insertByte(0x0f);
	insertByte(0xb6);
	insertModRM(des,src);
    }

    /**
       Move with Sign-Extend (short to register) (3 clks)
    */
    public void movswl(Opr src,Reg des) {
	realloc();
	insertByte(0x0f);
	insertByte(0xbf);
	insertModRM(des,src);
    }

    /**
       Move with Sign-Extend (byte to register) (3 clks)
    */
    public void movsbl(Opr src,Reg des) {
	realloc();
	insertByte(0x0f);
	insertByte(0xbe);
	insertModRM(des,src);
    }  

    /**
       No Operation (1 clks)
    */
    public void nop() {
	realloc();
	insertByte(0x90);
    }

    /**
       Input from Port (7 clks)
    */
    public void inb(byte ib, Reg al) {
	realloc();
	if (al.value!=0) throw new Error("wrong Register");
	insertByte(0xE4);
	insertByte(ib);
    }

    public void inb(Reg dx, Reg al) {
	realloc();
	if (al.value!=0) throw new Error("wrong Register");
	if (dx.value!=2) throw new Error("wrong Register");
	insertByte(0xEC);	
    }

    public void inl(byte ib, Reg eax) {
	realloc();
	if (eax.value!=0) throw new Error("wrong Register");
	insertByte(0xE5);
	insertByte(ib);
    }

    public void inl(Reg dx, Reg eax) {
	realloc();
	if (eax.value!=0) throw new Error("wrong Register");
	if (dx.value!=2) throw new Error("wrong Register");
	insertByte(0xED);
    }

    public void inw(byte ib, Reg ax) {
	realloc();
	if (ax.value!=0) throw new Error("wrong Register");
	insertByte(0x66);
	insertByte(0xE5);
	insertByte(ib);
    }

    public void inw(Reg dx, Reg ax) {
	realloc();
	if (ax.value!=0) throw new Error("wrong Register");
	if (dx.value!=2) throw new Error("wrong Register");
	insertByte(0x66);
	insertByte(0xED);
    }

    /**
       Output to Port (12 clks)
    */
    public void outb(Reg al, byte ib) {
	realloc();
	if (al.value!=0) throw new Error("wrong Register");
	insertByte(0xE6);
	insertByte(ib);
    }

    public void outb(Reg al, Reg dx) {
	realloc();
	if (al.value!=0) throw new Error("wrong Register");
	if (dx.value!=2) throw new Error("wrong Register");
	insertByte(0xEE);
    }

    public void outw(Reg ax, byte ib) {
	realloc();
	if (ax.value!=0) throw new Error("wrong Register");
	insertByte(0x66);
	insertByte(0xE7);
	insertByte(ib);
    }

    public void outw(Reg ax, Reg dx) {
	realloc();
	if (ax.value!=0) throw new Error("wrong Register");
	if (dx.value!=2) throw new Error("wrong Register");
	insertByte(0x66);
	insertByte(0xEF);
    }

    public void outl(Reg eax, byte ib) {
	realloc();
	if (eax.value!=0) throw new Error("wrong Register");
	insertByte(0xE7);
	insertByte(ib);
    }

    public void outl(Reg eax, Reg dx) {
	realloc();
	if (eax.value!=0) throw new Error("wrong Register");
	if (dx.value!=2) throw new Error("wrong Register");
	insertByte(0xEF);
    }

    /**
       write to model specific register (30-45 clks)

       ecx  | register
       =============================
       0x00 | machine check address
       0x01 | machine check type
       =============================
       0x10 | time stamp counter
       0x11 | control and event select
       0x12 | counter 0
       0x13 | counter 1

    */
    public void wrmsr() {
	realloc();
	insertByte(0x0f);
	insertByte(0x30);
    }

    /**
       read from model specific register (20-24 clks)

       see wrmsr() for register selection
     */
    public void rdmsr() {
	realloc();
	insertByte(0x0f);
	insertByte(0x32);
    }
	

    /**
       Read from Time Stamp Counter 
       return EDX:EAX
    */
    public void rdtsc() {
	realloc();
	insertByte(0x0f);
	insertByte(0x31);
    }

    /** 
       read performance monitor counter
       (only P6)
       
       ecx = 0 : return EDX:EAX counter0
       ecx = 1 : return EDX:EAX counter1

    */
    public void rdpmc() {
	realloc();
	insertByte(0x0f);
	insertByte(0x33);
    }



    /**
       test - logical compare (1/2 clks)
    */
    public void test(Opr src, Reg des) {
	realloc();
	insertByte(0x85); 
	insertModRM(des, src);
    }

    public void test(int immd, Opr des) {
	realloc();
	if ((des.tag==Opr.REG)&&(des.value==0)) {
	    insertByte(0xA9);
	    insertConst4(immd);
	} else {
	    insertByte(0xF7);
	    insertModRM(0,des);
	    insertConst4(immd);
	}
    }

    /** 
	Insert a single byte constant 
    */ 
    public void insertConst1(int value) {
	realloc();
	code[ip++] = (byte)value;
    }    
  
    /** 
	Insert a four byte constant 
    */ 
    public void insertConst4(int value) {
	realloc();
	code[ip++] = (byte) value; 
	code[ip++] = (byte)(value >> 8); 
	code[ip++] = (byte)(value >> 16); 
	code[ip++] = (byte)(value >> 24);
    }

    private void insertConst4At(int ncIndex, int value) {
	code[ncIndex++] = (byte) value; 
	code[ncIndex++] = (byte)(value >> 8); 
	code[ncIndex++] = (byte)(value >> 16); 
	code[ncIndex++] = (byte)(value >> 24);
    }

    /** 
	Insert a four byte constant with an unknown value. 
	(must be resolved before the code is installed) 
    */ 
    public void insertConst4(SymbolTableEntryBase entry) {
	realloc();
	entry.initNCIndex(ip, 4);  // size is always 4 bytes 
	symbolTable.add(entry); 
	ip += 4; 
    }
    
    // (immd>>8)==0
    public boolean is8BitValue(int value) {
	if (value < 0) value = -value;
	return ((value >> 7) == 0);
    }

    /** 
	Insert a 0 byte constant with an unknown value. 
	(contains information about current code position, i.e., a stack map) 
    */ 
    public void insertConst0(SymbolTableEntryBase entry) {
	entry.initNCIndex(ip, 0);  // size is always 0 bytes 
	symbolTable.add(entry); 
    }


    /**
       Intel Architecture Optimization. Reference Manual (chapter 2,page 11)
       "Pentium II and III processors have a cache line size of 32 byte.
       Since the instruction prefetch buffers fetch 16-byte boundaries,
       code alignment has a direct impact on prefetch buffer efficiency"
       
       * Loop entry labels should be 16-byte-aligned when less then 
       eight byte away from a 16-byte boundary.
       
       * Labels that follow an unconditional branch of function call
       should be aligend as above.
       
       * Labels that follow a conditional branch need _not_ be aligned.
    */
    public void alignCode() {
	int drift = ip % 16;
	if (drift < 8) {
	    for (int i = 0; i < drift; i++) nop();
	}
    }
    
    /** 
	Initialized the target position of 'jumpObject'. 
	(Call insertConst4() for corresponding jump instruction) 
    */ 
    public void addJumpTarget(UnresolvedJump jumpObject) {
	if (doAlignJumpTargets) while ((ip % 4) != 0) nop();
	jumpObject.setTargetNCIndex(ip); 
    }

    public void alignIP() {
	int distance = (ip % 16);
	if (distance < 8) alignIP_16_Byte();
    }

    public void alignIP_4_Byte() {
	while ((ip % 4)!=0) nop();
    }

    public void alignIP_16_Byte() {
	while ((ip % 16)!=0) nop();
    }

    public void alignIP_32_Byte() {
	while ((ip % 32) != 0) nop();
    }

    public void setExceptionTarget(UnresolvedJump handler) {
	handler.setTargetNCIndex(ip);
    }

    /**
       Add an entry to the exception table of the method.
       The runtime system searches the entries in the order of these calls.
    */
    public void addExceptionEntry(UnresolvedJump handler) {
	symbolTable.add(handler);
    }

    /** 
	Make a symbol table entry relative. 
	If you use insertConst4(), this class assumes that 
	the value to be inserted is absolute. But if the 
	inserted value is a jump offset it is relative to 
	the instruction pointer of the next instruction. 
	That is what you can tell the compiler with this 
	method. 
    */ 
    public void makeRelative(SymbolTableEntryBase entry) {
	entry.makeRelative(ip); 
    }
    
    /**
       Called after each instruction. 
    */ 
    public void endInstr() {
	//if (DebugConf.doPrintBinaryCode) Debug.out.println(""); 
	//      currentInstruction.machinecode = new byte[numBytesMachinecode];
	//      System.arraycopy(currentMachinecode, 0, currentInstruction.machinecode, 0, numBytesMachinecode);
	//      numBytesMachinecode = 0;
    }

    // ***** Management stuff ***** 
    
    public void finishCode() {
    }
    
    /** 
     * Apply all resolveable symbol table entries.
     * (e.g. insert jump offsets ....)
     * After calling this method, the vector 'symbolTable' 
     * contains all symbol table entries that are not resolveable.
     * If you want to install the compiled code after calling this 
     * method, this vector should be empty. 
     * @param codeBase
     */ 
    public void resolve(int codeBase) {
	Enumeration enume = Collections.enumeration(symbolTable); 
	ArrayList unresolvedEntries = new ArrayList(); 
	while(enume.hasMoreElements()) {
	    SymbolTableEntryBase entry = (SymbolTableEntryBase)enume.nextElement(); 
	    if (entry.isReadyForApply()) 
		entry.apply(code, codeBase);
	    else 
		unresolvedEntries.add(entry); 
	}
	symbolTable = unresolvedEntries; 
    }

    // ***** Building of Debug messages ****** 
    
    String constToString(int value) {
	return String.valueOf(value);
    }

    String constToString(SymbolTableEntryBase entry) {
	return entry.getDescription(); 
    }
    
    String const1ToString(int value) {
	return String.valueOf(value);
    }
    
    private static final String[] REGNAME = {
	"ax", "cx", "dx", "bx", "sp", "bp", "si", "di"
    }; 
    
    public static String regToString(int reg) {
	return "%e" + REGNAME[reg]; 
    }
    
    public static final int EAX = 0; 
    public static final int ECX = 1; 
    public static final int EDX = 2; 
    public static final int EBX = 3; 
    public static final int ESP = 4; 
    public static final int EBP = 5; 
    public static final int ESI = 6; 
    public static final int EDI = 7; 
    
    // ***** Exceptions ***** 
    /*
    public void addExceptionRangeStart(NCExceptionHandler handler) {
	handler.setRangeStart(ip); 
    }

    public void addExceptionRangeEnd(NCExceptionHandler handler) {
	handler.setRangeEnd(ip); 
    }
    */
    /** 
	add a start of an exception handler. 
    */
    /* 
    public void addExceptionHandler(NCExceptionHandler handler) {
	handler.setHandlerStart(ip); 
	exceptionHandlers.addElement(handler); 
    }
    */
    
    /** 
	return an array of all exception handlers of this 
	method. (these handlers contain the native code indices 
	of the range start, range end and of the handler start 
     * @return 
    */ 
    public NCExceptionHandler[] getExceptionHandlers() {
	NCExceptionHandler[] handlerArray = 
	new NCExceptionHandler[exceptionHandlers.size()]; 
	for(int i = 0; i < exceptionHandlers.size(); i++) {
	    handlerArray[i] = (NCExceptionHandler)exceptionHandlers.get(i); 
	    //Debug.assert(handlerArray[i].isFinished()); 
	}
	return handlerArray; 
    }

    // ***** Printing ***** 
    
    public String getBinaryCodeAsHex(int firstByte, int stopByte) {
	String s = ""; 
	for(int i=firstByte; i<stopByte; i++) {
	    String hex = Integer.toHexString(code[i] & 0xff); 
	    if (hex.length()==1) hex = "0" + hex; 
	    s = s + hex  + " "; 
	}
	return s; 
    }
    
    // returns a hexdump of the compiled function 
    public String getBinaryCodeAsHex() {
	return getBinaryCodeAsHex(0, ip); 
    }
    
    private String getBinaryCodeAsAssembler(int firstByte, int stopByte) {
	String s = ""; 
	for(int i=firstByte; i<stopByte; i++) {
	  String hex = Integer.toHexString(code[i] & 0xff); 
	  if (hex.length()==1) hex = "0" + hex; 
	  s = s + hex  + " "; 
	}
	return s; 
    }
    
    // returns a hexdump of the compiled function 
    public String getBinaryCodeAsAssembler() {
	return getBinaryCodeAsAssembler(0, ip); 
    }
    
    /** 
	excpected maximal length of a printed assembler instruction 
    */ 
    private final static int STRLEN = 30; 
    
    public void printInstr(String instr, String arg1, SymbolTableEntryBase arg2) {
	//      currentInstruction = new DisassInstr(ip, instr, arg1, arg2);
      //      instructions.addElement(currentInstruction);
    }

    public void printInstr(String instr, SymbolTableEntryBase arg1, String arg2) {
	//      currentInstruction = new DisassInstr(ip, instr, arg1, arg2);
	//      instructions.addElement(currentInstruction);
    }
    
    public void printInstr(String instr, String arg1, SymbolTableEntryBase arg2, String arg3) {
	//      currentInstruction = new DisassInstr(ip, instr, arg1, arg2, arg3);
	//      instructions.addElement(currentInstruction);
    }

    public void printInstr(String instr) {
	//      currentInstruction = new DisassInstr(ip, instr);
	//      instructions.addElement(currentInstruction);
    }
    
    public void printInstr(String instr, String arg1, String arg2) {
	//      currentInstruction = new DisassInstr(ip, instr, arg1, arg2);
	//      instructions.addElement(currentInstruction);
    }
    
    public void printInstr(String instr, SymbolTableEntryBase arg1) {
      //      currentInstruction = new DisassInstr(ip, instr, arg1);
	//      instructions.addElement(currentInstruction);
    }
    public void printJumpTarget(UnresolvedJump entry) {
	//      currentInstruction = new DisassInstr(ip, entry);
	//      instructions.addElement(currentInstruction);
      endInstr();
    }
    
    public void printHexByte(int value) {
	String hex = Integer.toHexString(value & 0xff); 
	if (hex.length()==1) hex = "0" + hex; 
	Debug.out.print(hex + " "); 
    }    
    
    public void printHexInt(int value) {
	String hex = Long.toHexString(value & 0xffffffffL);         
	Debug.out.print( "00000000".substring(Math.min(hex.length(),8)) + hex + " "); 
    }
    

    public void printInstructions() {
	//	for(int i=0; i<instructions.size(); i++) {
	//	    Debug.out.println(instructions.elementAt(i));
	//	}
    }
    
    public void printGASInstructions(PrintStream out) {
	//	for(int i=0; i<instructions.size(); i++) {
	//	    out.println(((DisassInstr)instructions.elementAt(i)).toGASFormat());
	//	}
    }
    
    public void startBC(int bcPosition) {
	bcIndex = bcPosition;
	startIP = ip;
    }
    
    public void endBC() {
	instructionTable.add(new int[] { bcIndex, startIP, ip });	
    }
    
    public ArrayList getInstructionTable() {
	return instructionTable;
    }
}
