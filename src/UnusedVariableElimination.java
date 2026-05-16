import org.bytedeco.llvm.LLVM.*;
import org.llvm4j.llvm4j.Module;

import java.util.HashSet;
import java.util.Set;

import static org.bytedeco.llvm.global.LLVM.*;

public class UnusedVariableElimination {

    public static boolean run(Module module) {
        LLVMModuleRef moduleRef = module.getRef();
        boolean changed = false;

        for (LLVMValueRef function = LLVMGetFirstFunction(moduleRef);
             function != null; function = LLVMGetNextFunction(function)) {
            changed |= optimizeFunction(function);
        }
        return changed;
    }

    private static boolean optimizeFunction(LLVMValueRef function) {
        boolean changed = false;
        Set<LLVMValueRef> unusedAllocas = new HashSet<>();

        for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
             basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {

            for (LLVMValueRef instruction = LLVMGetFirstInstruction(basicBlock);
                 instruction != null; instruction = LLVMGetNextInstruction(instruction)) {

                if (LLVMIsAAllocaInst(instruction) != null) unusedAllocas.add(instruction);
                else {
                    int numOps = LLVMGetNumOperands(instruction);
                    for (int i = 0; i < numOps; i++) {
                        LLVMValueRef op = LLVMGetOperand(instruction, i);
                        if (LLVMIsAStoreInst(instruction) != null && i == 1) continue;
                        unusedAllocas.remove(op);
                    }
                }
            }
        }

        Set<LLVMValueRef> toRemove = new HashSet<>();

        for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
             basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {

            for (LLVMValueRef instruction = LLVMGetFirstInstruction(basicBlock);
                 instruction != null; instruction = LLVMGetNextInstruction(instruction)) {

                if (LLVMIsAStoreInst(instruction) != null) {
                    LLVMValueRef ptr = LLVMGetOperand(instruction, 1);
                    if (unusedAllocas.contains(ptr)) toRemove.add(instruction);
                }
            }
        }
        toRemove.addAll(unusedAllocas);

        for (LLVMValueRef instruction : toRemove) {
            LLVMInstructionEraseFromParent(instruction);
            changed = true;
        }

        return changed;
    }
}
