
package jx.compiler.imcode.graph.inst; 

import java.util.ArrayList;
import jx.classfile.datatypes.*; 
import jx.classfile.*;
import jx.zero.Debug; 

import jx.compiler.*;
import jx.compiler.backend.*;
import jx.compiler.imcode.*;
import jx.compiler.imcode.graph.*;

// ***** IMStoreArray *****

final public class IMStoreArray extends IMOperant  {
    private IMOperant iOpr;
    private IMOperant aOpr;
    private IMOperant rvalue;

    public IMStoreArray(CodeContainer container,int bc,int bcpos) {
	super(container);
	bytecode    = bc;
	bcPosition  = bcpos;
	datatype    = BCBasicDatatype.INT + (bc-Opcodes.IASTORE);
    }

    @Override
    public IMNode processStack(VirtualOperantenStack stack,IMBasicBlock basicBlock) {
	//stack.store(bcPosition);
	rvalue = stack.pop();
	iOpr   = stack.pop();
	aOpr   = stack.pop();
	//stack.store();
	return this;
    }

    @Override
    public IMNode inlineCode(CodeVector iCode,int depth, boolean forceInline) throws CompileException {
	aOpr   = (IMOperant)aOpr.inlineCode(iCode, depth, forceInline);
	iOpr   = (IMOperant)iOpr.inlineCode(iCode, depth, forceInline);
	rvalue = (IMOperant)rvalue.inlineCode(iCode, depth, forceInline);
	return this;
    }

    @Override
    public IMNode constant_folding() throws CompileException{
	rvalue = (IMOperant)rvalue.constant_folding();
	aOpr   = (IMOperant)aOpr.constant_folding();
	iOpr   = (IMOperant)iOpr.constant_folding();
	return this;
    }

    @Override
    public IMNode assignNewVars(CodeContainer newContainer,int slots[],IMOperant opr[],int retval,int bcPos) throws CompileException {
	bcPosition = bcPos;
	init(newContainer);

	rvalue = (IMOperant)rvalue.assignNewVars(newContainer,slots,opr,retval,bcPos);
	iOpr   = (IMOperant)iOpr.assignNewVars(newContainer,slots,opr,retval,bcPos);
	aOpr   = (IMOperant)aOpr.assignNewVars(newContainer,slots,opr,retval,bcPos);

	return this;
    }

    @Override
    public String toString() {
	return aOpr.toString()+"["
	    +iOpr.toString()+"] = "
	    +rvalue.toString();
    }

    @Override
    public int getNrRegs() { return rvalue.getNrRegs() + aOpr.getNrRegs() + iOpr.getNrRegs(); }

    @Override
    public void getCollectVars(ArrayList vars) { 
	rvalue.getCollectVars(vars);
	aOpr.getCollectVars(vars);
	iOpr.getCollectVars(vars);
    }

    // IMStoreArray
    @Override
    public void translate(Reg result) throws CompileException {
	translateValue(rvalue, result);
	
	Reg array = regs.chooseIntRegister(result);
	aOpr.translate(array);

	code.startBC(bcPosition);

	if (aOpr.checkReference())
	    execEnv.codeCheckReference(this, array, bcPosition);

	if (false && iOpr.isConstant() && (((IMConstant)iOpr).getIntValue() < 128)) {
	    int index = ((IMConstant)iOpr).getIntValue();
	    if (aOpr.checkArrayRange(index)) 
		execEnv.codeCheckArrayRange(this, array, index, bcPosition);
	    execEnv.codePutArrayField(this, array, datatype, index, result, bcPosition);
	} else {
	    Reg indx  = regs.chooseIntRegister(result, array);
	    iOpr.translate(indx);
	    if (aOpr.checkArrayRange(iOpr)) 
		execEnv.codeCheckArrayRange(this, array, indx, bcPosition);

	    if (datatype == BCBasicDatatype.REFERENCE) 
		execEnv.codeCheckMagic(this, result, bcPosition);

	    execEnv.codePutArrayField(this, array, datatype, indx, result, bcPosition);
	    regs.freeIntRegister(indx);
	}

	code.endBC();

	regs.freeIntRegister(array);
    }
 
    // IMStoreArray
    @Override
    public void translate(Reg64 result) throws CompileException {
	// array, index, value: the order Java evaluates them in
	Reg array = regs.chooseIntRegister(null);
	aOpr.translate(array);
	Reg indx = regs.chooseIntRegister(array);
	iOpr.translate(indx);
	Reg64 value = regs.chooseLongRegisterAvoiding(array, indx);
	rvalue.translate(value);

	code.startBC(bcPosition);
	regs.readIntRegister(array);
	if (aOpr.checkReference())
	    execEnv.codeCheckReference(this, array, bcPosition);
	regs.readIntRegister(indx);
	if (aOpr.checkArrayRange(iOpr))
	    execEnv.codeCheckArrayRange(this, array, indx, bcPosition);
	execEnv.codePutArrayFieldLong(this, array, indx, value, bcPosition);
	code.endBC();

	regs.freeLongRegister(value);
	regs.freeIntRegister(indx);
	regs.freeIntRegister(array);
    }

    @Override
    public void translate(RegFloat result) throws CompileException {
	// the value goes through an int register, see translateValue
	Reg rval = regs.getIntRegister(Reg.any);
	translate(rval);
	regs.freeIntRegister(rval);
    }

    @Override
    public void translate(RegDouble result) throws CompileException {
	// array and index first: int registers survive the calls the value may make
	Reg array = regs.chooseIntRegister(null);
	aOpr.translate(array);
	Reg indx = regs.chooseIntRegister(array);
	iOpr.translate(indx);
	RegDouble value = regs.chooseDoubleRegister();
	rvalue.translate(value);
	regs.readIntRegister(array);
	regs.readIntRegister(indx);

	code.startBC(bcPosition);
	if (aOpr.checkReference())
	    execEnv.codeCheckReference(this, array, bcPosition);
	if (aOpr.checkArrayRange(iOpr))
	    execEnv.codeCheckArrayRange(this, array, indx, bcPosition);
	execEnv.codePutArrayFieldDouble(this, array, indx, value, bcPosition);
	code.endBC();

	regs.freeDoubleRegister(value);
	regs.freeIntRegister(indx);
	regs.freeIntRegister(array);
    }
}
