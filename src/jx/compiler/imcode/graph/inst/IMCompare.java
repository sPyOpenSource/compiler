
package jx.compiler.imcode.graph.inst; 

import jx.classfile.datatypes.*; 
import jx.classfile.*;
import jx.zero.Debug; 
import jx.compiler.*;
import jx.compiler.imcode.CodeContainer;
import jx.compiler.imcode.graph.*;
import jx.compiler.backend.*;

// ***** IMCompare *****

final  public class IMCompare extends IMBinaryOperator {

    public IMCompare(CodeContainer container,int bc,int bcpos) {    
    super(container);
    bytecode   = bc;
    bcPosition = bcpos;
    datatype = BCBasicDatatype.INT;
    }

    @Override
    public IMNode constant_folding() throws CompileException{
    if (rOpr.isOperator()) {
        rOpr = (IMOperant)((IMOperator)rOpr).constant_folding();
    }
    if (lOpr.isOperator()) {
        lOpr = (IMOperant)((IMOperator)lOpr).constant_folding();
    }
    if (rOpr.isConstant() && lOpr.isConstant()) {
        if (opts.doVerbose("cf")) Debug.out.println("-- no folding "+toString());
    }
    return this;
    }

    @Override
    public String toString() {
    return "compare("+lOpr.toString()+","+rOpr.toString()+")";
    }

    // IMCompare for long, float and double read spec
    @Override
    public void translate(Reg result) throws CompileException {    
    if (opts.isOption("long") && bytecode == Opcodes.LCMP) {
        execEnv.codeLongCompare(this, lOpr, rOpr, result, bcPosition);
        return ;
    }
    switch (bytecode) {
        case Opcodes.FCMPL:
        case Opcodes.FCMPG: {
            RegFloat a = regs.chooseFloatRegister();
            RegFloat b = translateFloatOperands(lOpr, rOpr, a);
            code.startBC(bcPosition);
            regs.allocIntRegister(result, BCBasicDatatype.INT);
            code.ucomiss(b, a);
            code.floatCompareResult(result, bytecode == Opcodes.FCMPL ? -1 : 1);
            regs.freeFloatRegister(b);
            regs.freeFloatRegister(a);
            code.endBC();
            return;
        }
        case Opcodes.DCMPL:
        case Opcodes.DCMPG: {
            RegDouble a = regs.chooseDoubleRegister();
            RegDouble b = translateDoubleOperands(lOpr, rOpr, a);
            code.startBC(bcPosition);
            regs.allocIntRegister(result, BCBasicDatatype.INT);
            code.ucomisd(b, a);
            code.floatCompareResult(result, bytecode == Opcodes.DCMPL ? -1 : 1);
            regs.freeDoubleRegister(b);
            regs.freeDoubleRegister(a);
            code.endBC();
            return;
        }
        default:
            execEnv.codeThrow(this,-11,bcPosition);
    }
    }
}
