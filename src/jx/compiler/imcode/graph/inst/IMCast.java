
package jx.compiler.imcode.graph.inst; 

import jx.classfile.datatypes.*; 
import jx.classfile.*;
import jx.zero.Debug;

import jx.compiler.*;
import jx.compiler.imcode.CodeContainer;
import jx.compiler.imcode.VirtualOperantenStack;
import jx.compiler.imcode.graph.IMBasicBlock;
import jx.compiler.imcode.graph.IMNode;
import jx.compiler.imcode.graph.IMUnaryOperator;
import jx.compiler.backend.*;

final  public class IMCast extends IMUnaryOperator {
    private int shortOpr;

    public IMCast(CodeContainer container, int bc, int bcpos) {	
	super(container);
	bytecode   = bc;
	bcPosition = bcpos;
	shortOpr   = bc - Opcodes.I2L;
	switch (shortOpr) {
                // i2<x>
            case 0: datatype = BCBasicDatatype.LONG;break;
            case 1: datatype = BCBasicDatatype.FLOAT;break;
            case 2: datatype = BCBasicDatatype.DOUBLE;break;
                // l2<x>
            case 3: datatype = BCBasicDatatype.INT;break;
            case 4: datatype = BCBasicDatatype.FLOAT;break;
            case 5: datatype = BCBasicDatatype.DOUBLE;break;
                // f2<x>
            case 6: datatype = BCBasicDatatype.INT;break;
            case 7: datatype = BCBasicDatatype.LONG;break;
            case 8: datatype = BCBasicDatatype.DOUBLE;break;
                // d2<x>
            case 9: datatype = BCBasicDatatype.INT;break;
            case 10: datatype = BCBasicDatatype.LONG;break;
            case 11: datatype = BCBasicDatatype.FLOAT;break;
                // i2<x>
            case 12: datatype = BCBasicDatatype.BYTE;break;
            case 13: datatype = BCBasicDatatype.CHAR;break;
            case 14: datatype = BCBasicDatatype.SHORT;break;
	}
    }

    @Override
    public IMNode processStack(VirtualOperantenStack stack, IMBasicBlock basicBlock) {
	operant = stack.pop();
	stack.push(this);
	return null;
    }

    @Override
    public String toString() {
	switch (datatype) {
	case 0: return "(int)" + operant.toString();
	case 1: return "(long)" + operant.toString();
	case 2: return "(float)" + operant.toString();
	case 3: return "(double)" + operant.toString();
	case 5: return "(byte)" + operant.toString();
	case 6: return "(char)" + operant.toString();
	case 7: return "(short)" + operant.toString();
	default: return "<error>";
	}
    }

    @Override
    public void translate(RegFloat result) throws CompileException {
        switch (shortOpr) {
            case 1: // i2f
                Reg regI = regs.chooseIntRegister();
                operant.translate(regI);
                code.startBC(bcPosition);
                regs.writeFloatRegister(result);
                code.cvtsi2ss(regI, result);
                regs.freeIntRegister(regI);
                code.endBC();
                break;
            case 4: // l2f
                if (!opts.isOption("long")) {
                    // without -x:long there is no long code to translate
                    execEnv.codeThrow(this, -11, bcPosition);
                    break;
                }
                Reg64 regL = regs.chooseLongRegister();
                operant.translate(regL);
                code.startBC(bcPosition);
                regs.readLongRegister(regL);
                regs.writeFloatRegister(result);
                code.long2float(regL, result);
                regs.freeLongRegister(regL);
                code.endBC();
                break;
            case 11: // d2f
                RegDouble regD = regs.chooseDoubleRegister();
                operant.translate(regD);
                code.startBC(bcPosition);
                regs.writeFloatRegister(result);
                code.cvtsd2ss(regD, result);
                regs.freeDoubleRegister(regD);
                code.endBC();
                break;
            default:
                execEnv.codeThrow(this, -11, bcPosition);
        }
    }

    @Override
    public void translate(RegDouble result) throws CompileException {
        switch (shortOpr) {
            case 2: // i2d
                Reg regI = regs.chooseIntRegister();
                operant.translate(regI);
                code.startBC(bcPosition);
                regs.writeDoubleRegister(result);
                code.cvtsi2sd(regI, result);
                regs.freeIntRegister(regI);
                code.endBC();
                break;
            case 5: // l2d
                if (!opts.isOption("long")) {
                    execEnv.codeThrow(this, -11, bcPosition);
                    break;
                }
                Reg64 regL = regs.chooseLongRegister();
                operant.translate(regL);
                code.startBC(bcPosition);
                regs.readLongRegister(regL);
                regs.writeDoubleRegister(result);
                code.long2double(regL, result);
                regs.freeLongRegister(regL);
                code.endBC();
                break;
            case 8: // f2d
                RegFloat regF = regs.chooseFloatRegister();
                operant.translate(regF);
                code.startBC(bcPosition);
                regs.writeDoubleRegister(result);
                code.cvtss2sd(regF, result);
                regs.freeFloatRegister(regF);
                code.endBC();
                break;
            default:
                execEnv.codeThrow(this, -11, bcPosition);
        }
    }

    @Override
    public void translate(Reg result) throws CompileException {

	switch (shortOpr) {
	    // i2<x>
	case 0: // LONG
	case 1: // FLOAT
	case 2: // DOUBLE
	    execEnv.codeThrow(this, -11, bcPosition);
	    //Debug.out.println(toReadableString());
	    //throw new CompileException(getLineInfo()+": wrong cast called!");
	    // l2<x>
	case 3: // l2i
	    if (!opts.isOption("long")) {
		System.out.println("warn: long cast to int not supported use -x:long");
		regs.allocIntRegister(result, BCBasicDatatype.INT);
		code.xorl(result, result);
		execEnv.codeThrow(this, -11, bcPosition);
		return;
	    }

	    if (result.any()) { regs.setAnyIntRegister(result, Reg.eax); }

	    Reg64 reg64 = Reg64.extendLowRegister(result);

	    if (reg64 != null) {
		operant.translate(reg64);
		regs.freeIntRegister(reg64.high);
		/* result == reg64.low */
	    } else {
		reg64 = regs.chooseLongRegister();
		operant.translate(reg64);
		regs.freeIntRegister(reg64.high);
		regs.allocIntRegister(result, BCBasicDatatype.INT);
		code.movl(reg64.low, result);
		regs.freeIntRegister(reg64.low);
	    }
	    break;
	case 6: { // f2i
	    RegFloat regF = regs.chooseFloatRegister();
	    operant.translate(regF);
	    code.startBC(bcPosition);
	    regs.allocIntRegister(result, BCBasicDatatype.INT);
	    code.f2i(regF, result);
	    regs.freeFloatRegister(regF);
	    code.endBC();
	    break;
	}
	case 9: { // d2i
	    RegDouble regD = regs.chooseDoubleRegister();
	    operant.translate(regD);
	    code.startBC(bcPosition);
	    regs.allocIntRegister(result, BCBasicDatatype.INT);
	    code.d2i(regD, result);
	    regs.freeDoubleRegister(regD);
	    code.endBC();
	    break;
	}
	    // i2<x>
	case 12: // i2b
	    if (result.value != 0) {
		Reg regEAX = regs.getIntRegister(Reg.eax);
		operant.translate(regEAX);
		code.cbw();
		code.cwde();
		regs.allocIntRegister(result,BCBasicDatatype.INT);
		code.movl(regEAX,result);
		regs.freeIntRegister(regEAX);
	    } else {
		operant.translate(result);
		code.cbw();
		code.cwde();
	    }	    
	    break;
	case 13: // i2c
	    operant.translate(result);
	    regs.writeIntRegister(result);
	    code.andl(0x0000ffff,result);
	    break;
	case 14: // i2s
	    if (result.value!=0) {
		Reg regEAX = regs.getIntRegister(Reg.eax);
		operant.translate(regEAX);
		code.cwde();
		regs.allocIntRegister(result,BCBasicDatatype.INT);
		code.movl(regEAX,result);
		regs.freeIntRegister(regEAX);
	    } else {
		operant.translate(result);
		code.cwde();
	    }
	    break;
	}
    }

    // IMCast
    public void translate(Reg64 result) throws CompileException {
 	switch (shortOpr) {
	case 0: // i2l
	    if (!opts.isOption("long")) {
		System.out.println("warn: int cast to long not supported use -x:long");
		execEnv.codeThrow(this,-11,bcPosition);
		return;
	    }	    
 	    if (result.equals(Reg64.eax)) {
		operant.translate(result.low);
		regs.allocIntRegister(result.high,BCBasicDatatype.INT);
		code.cdq();
	    } else {
		Reg64 tmp = regs.getLongRegister(Reg64.eax);
		operant.translate(tmp.low);

		regs.allocIntRegister(tmp.high,BCBasicDatatype.INT);
		code.cdq();

		regs.allocLongRegister(result);
		code.movl(tmp.low,result.low);
		code.movl(tmp.high,result.high);

		regs.freeLongRegister(tmp);
	    }
	    break;
	case 7: { // f2l
	    RegFloat regF = regs.chooseFloatRegister();
	    operant.translate(regF);
	    code.startBC(bcPosition);
	    regs.allocLongRegister(result);
	    code.float2long(regF, result);
	    regs.freeFloatRegister(regF);
	    code.endBC();
	    break;
	}
	case 10: { // d2l
	    RegDouble regD = regs.chooseDoubleRegister();
	    operant.translate(regD);
	    code.startBC(bcPosition);
	    regs.allocLongRegister(result);
	    code.double2long(regD, result);
	    regs.freeDoubleRegister(regD);
	    code.endBC();
	    break;
	}
	default:
	    throw new CompileException(getLineInfo()+": unknown cast!");
	}
    }
}
