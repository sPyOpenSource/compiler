
package jx.compiler.imcode.graph.inst; 

import jx.classfile.constantpool.*; 
import jx.classfile.datatypes.*; 
import jx.compiler.*;
import jx.compiler.backend.*;
import java.util.ArrayList;
import jx.compiler.imcode.*;
import jx.compiler.imcode.graph.*;

// ***** IMPutField *****

final public class IMPutField extends IMOperant  {

    private final FieldRefCPEntry cpEntry;
    private IMOperant rvalue;
    private IMOperant obj;
    private final String fieldType;

    public IMPutField(CodeContainer container,int bc,int bcpos,FieldRefCPEntry cpEntry) {
	super(container);
	bytecode     = bc;
	bcPosition   = bcpos;
	this.cpEntry = cpEntry;
	fieldType    = cpEntry.getMemberTypeDesc();
	datatype     = BasicTypeDescriptor.getBasicDatatypeOf(fieldType);
    }

    public IMNode processStack(VirtualOperantenStack stack,IMBasicBlock basicBlock) throws CompileException {
	rvalue = stack.pop();
	obj   = stack.pop();
	stack.store(bcPosition);
	return this;
    }

    public IMNode inlineCode(CodeVector iCode,int depth, boolean forceInline) throws CompileException {
	obj    = (IMOperant)obj.inlineCode(iCode, depth, forceInline);
	rvalue = (IMOperant)rvalue.inlineCode(iCode, depth, forceInline);
	return this;
    }

    public IMNode constant_folding() throws CompileException{
	obj = (IMOperant)obj.constant_folding();
	rvalue = (IMOperant)rvalue.constant_folding();
	return this;
    }

    public IMNode assignNewVars(CodeContainer newContainer,int slots[],IMOperant opr[],int retval,int bcPos) throws CompileException {
	bcPosition = bcPos;
	init(newContainer);
	obj    = (IMOperant)obj.assignNewVars(newContainer,slots,opr,retval,bcPos);
	rvalue = (IMOperant)rvalue.assignNewVars(newContainer,slots,opr,retval,bcPos);
	return this;
    }

    public String toString() {
	return obj.toString()+"."+cpEntry.getMemberName()+" = " + rvalue.toString();
    }

    public void getCollectVars(ArrayList vars) { 
	obj.getCollectVars(vars);
	rvalue.getCollectVars(vars); 
    }

    public int getNrRegs() { return obj.getNrRegs() + rvalue.getNrRegs(); }

    // IMPutField
    public void translate(Reg result) throws CompileException {
	Reg value =regs.chooseIntRegister(null);
	Reg refObj=regs.chooseIntRegister(value);

	translateValue(rvalue, value);
	obj.translate(refObj);
	regs.readIntRegister(value);

	code.startBC(bcPosition);
	
	if (obj.checkReference()) 
	    execEnv.codeCheckReference(this,refObj,bcPosition);

	if (datatype==BCBasicDatatype.REFERENCE) 
	    execEnv.codeCheckMagic(this,value,bcPosition);

	execEnv.codePutField(this,cpEntry,refObj,value,bcPosition);
	code.endBC();

	regs.freeIntRegister(refObj);
	regs.freeIntRegister(value);
    }

    public void translate(Reg64 result) throws CompileException {

	if (datatype!=BCBasicDatatype.LONG) throw new CompileException("wrong datatype");

	//Reg64 value =regs.chooseLongRegister(null);
	Reg64 value = result;
	Reg   refObj=regs.chooseIntRegister(value.low,value.high);

	rvalue.translate(value);
	obj.translate(refObj);

	regs.readLongRegister(value);

	code.startBC(bcPosition);
	
	if (obj.checkReference()) 
	    execEnv.codeCheckReference(this,refObj,bcPosition);

	execEnv.codePutFieldLong(this,cpEntry,refObj,value,bcPosition);
	code.endBC();

	regs.freeIntRegister(refObj);
	regs.freeLongRegister(value);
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
	// the object first: int registers survive the calls the value may make
	Reg refObj = regs.chooseIntRegister(null);
	obj.translate(refObj);
	RegDouble value = regs.chooseDoubleRegister();
	rvalue.translate(value);
	regs.readIntRegister(refObj);

	code.startBC(bcPosition);
	if (obj.checkReference())
	    execEnv.codeCheckReference(this, refObj, bcPosition);
	execEnv.codePutFieldDouble(this, cpEntry, refObj, value, bcPosition);
	code.endBC();

	regs.freeDoubleRegister(value);
	regs.freeIntRegister(refObj);
    }
}
