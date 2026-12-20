package jx.compiler.imcode.graph.inst;

import jx.classfile.datatypes.*;

import jx.compiler.*;
import jx.compiler.backend.*;
import jx.compiler.imcode.*;
import jx.compiler.imcode.graph.*;

// ***** IMInvokeDynamic *****

/**
   invokedynamic (lambdas, method references, string concatenation from
   newer compilers). This compiler has no bootstrap methods, so the call
   throws when it runs ("unsupported", -11). The node still takes its
   arguments from the operand stack and gives a value of the right type,
   so that the code around it is translated correctly.
*/
final public class IMInvokeDynamic extends IMMultiOperant {

    private final String name;
    private final MethodTypeDescriptor typeDesc;

    public IMInvokeDynamic(CodeContainer container, int bc, int bcpos, String name, String descriptor) {
	super(container);
	bytecode   = bc;
	bcPosition = bcpos;
	this.name  = name;
	typeDesc   = new MethodTypeDescriptor(descriptor);
	datatype   = typeDesc.getBasicReturnType();
    }

    @Override
    public IMNode processStack(VirtualOperantenStack stack, IMBasicBlock basicBlock) throws CompileException {
	int[] argTypes = typeDesc.getBasicArgumentTypes();
	args = new IMOperant[argTypes.length];
	for (int i = argTypes.length - 1; i >= 0; i--) {
	    args[i] = stack.pop();
	}
	saveVarStackMap(frame);   // like any call: the throw is one
	if (datatype == BCBasicDatatype.VOID) {
	    return this;
	}
	stack.push(this);
	return null;
    }

    @Override
    public String toString() {
	return "invokedynamic " + name;
    }

    @Override
    public int getNrRegs() { return 1; }

    private void unsupported() throws CompileException {
	execEnv.codeThrow(this, -11, bcPosition);
    }

    @Override
    public void translate(Reg result) throws CompileException {
	unsupported();
	regs.allocIntRegister(result, BCBasicDatatype.INT);
	code.xorl(result, result);
    }

    @Override
    public void translate(Reg64 result) throws CompileException {
	unsupported();
	regs.allocLongRegister(result);
	code.xorl(result.low, result.low);
	code.xorl(result.high, result.high);
    }

    @Override
    public void translate(RegFloat result) throws CompileException {
	unsupported();
    }

    @Override
    public void translate(RegDouble result) throws CompileException {
	unsupported();
    }
}
