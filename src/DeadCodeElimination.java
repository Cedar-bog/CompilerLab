import org.bytedeco.llvm.LLVM.*;
import org.llvm4j.llvm4j.Module;

import java.util.*;

import static org.bytedeco.llvm.global.LLVM.*;

public class DeadCodeElimination {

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
        boolean localChanged;
        do {
            localChanged = replaceConstantBranches(function);
            localChanged |= removeUnreachableBlocks(function);
            localChanged |= mergeSinglePredecessorBlocks(function);
            changed |= localChanged;
        } while (localChanged);
        return changed;
    }

    // 将常量条件分支转换为无条件跳转
    private static boolean replaceConstantBranches(LLVMValueRef function) {
        boolean changed = false;
        LLVMBuilderRef builder = LLVMCreateBuilder();

        for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
             basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {

            LLVMValueRef term = LLVMGetBasicBlockTerminator(basicBlock);
            if (term == null || LLVMIsABranchInst(term) == null) continue;

            if (LLVMGetNumOperands(term) != 3) continue;

            LLVMValueRef cond = LLVMGetOperand(term, 0);
            if (LLVMIsAConstantInt(cond) == null) continue;

            long condVal = LLVMConstIntGetSExtValue(cond);
            LLVMBasicBlockRef target;
            if (condVal != 0) target = LLVMGetSuccessor(term, 0);
            else target = LLVMGetSuccessor(term, 1);

            LLVMPositionBuilderBefore(builder, term);
            LLVMBuildBr(builder, target);
            LLVMInstructionEraseFromParent(term);
            changed = true;
        }

        LLVMDisposeBuilder(builder);
        return changed;
    }

    // 删除不可达基本块
    private static boolean removeUnreachableBlocks(LLVMValueRef function) {
        boolean changed = false;

        LLVMBasicBlockRef entryBlock = LLVMGetEntryBasicBlock(function);

        boolean localChanged;

        do {
            localChanged = false;
            Map<LLVMBasicBlockRef, Integer> predCount = new HashMap<>();
            for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
                 basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {
                predCount.put(basicBlock, 0);
            }

            for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
                 basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {

                LLVMValueRef terminator = LLVMGetBasicBlockTerminator(basicBlock);
                if (terminator == null) continue;

                int numSuccessors = LLVMGetNumSuccessors(terminator);
                for (int i = 0; i < numSuccessors; i++) {
                    LLVMBasicBlockRef successor = LLVMGetSuccessor(terminator, i);
                    predCount.put(successor, predCount.get(successor) + 1);
                }
            }

            List<LLVMBasicBlockRef> toDelete = new ArrayList<>();

            for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
                 basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {

                if (!basicBlock.equals(entryBlock) && predCount.get(basicBlock) == 0)
                    toDelete.add(basicBlock);
            }

            for (LLVMBasicBlockRef basicBlock : toDelete) {
                List<LLVMValueRef> toDeleteInst = new ArrayList<>();

                for (LLVMValueRef instruction = LLVMGetFirstInstruction(basicBlock);
                     instruction != null; instruction = LLVMGetNextInstruction(instruction)) {
                    toDeleteInst.add(instruction);
                }

                for (LLVMValueRef instruction : toDeleteInst) LLVMInstructionEraseFromParent(instruction);

                LLVMRemoveBasicBlockFromParent(basicBlock);
                localChanged = true;
                changed = true;
            }

        } while (localChanged);

        return changed;
    }

    // 删除冗余跳转
    private static boolean mergeSinglePredecessorBlocks(LLVMValueRef function) {
        boolean changed = false;
        LLVMBuilderRef builder = LLVMCreateBuilder();

        boolean localChanged;

        do {
            localChanged = false;
            Map<LLVMBasicBlockRef, Integer> predCount = new HashMap<>();
            for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
                 basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {
                predCount.put(basicBlock, 0);
            }

            for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
                 basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {

                LLVMValueRef terminator = LLVMGetBasicBlockTerminator(basicBlock);
                if (terminator == null) continue;

                int numSuccessors = LLVMGetNumSuccessors(terminator);
                for (int i = 0; i < numSuccessors; i++) {
                    LLVMBasicBlockRef successor = LLVMGetSuccessor(terminator, i);
                    predCount.put(successor, predCount.get(successor) + 1);
                }
            }

            // 如果basicBlock有无条件跳转指令，且跳转目标基本块只有1个前驱，那么，将目标基本块的所有指令移过来，删除目标基本块，删除无条件跳转指令
            for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
                 basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {

                LLVMValueRef terminator = LLVMGetBasicBlockTerminator(basicBlock);
                if (terminator == null || LLVMIsABranchInst(terminator) == null) continue;
                if (LLVMGetNumOperands(terminator) != 1) continue;

                LLVMBasicBlockRef targetBasicBlock = LLVMGetSuccessor(terminator, 0);

                if (predCount.get(targetBasicBlock) == 1) {
                    List<LLVMValueRef> targetInstructions = new ArrayList<>();
                    for (LLVMValueRef instruction = LLVMGetFirstInstruction(targetBasicBlock);
                         instruction != null; instruction = LLVMGetNextInstruction(instruction)) {
                        targetInstructions.add(instruction);
                    }

                    LLVMInstructionEraseFromParent(terminator);

                    LLVMPositionBuilderAtEnd(builder, basicBlock);
                    for (LLVMValueRef instruction : targetInstructions) {
                        LLVMInstructionRemoveFromParent(instruction);
                        LLVMInsertIntoBuilder(builder, instruction);
                    }

                    LLVMRemoveBasicBlockFromParent(targetBasicBlock);

                    localChanged = true;
                    changed = true;
                    break;
                }
            }
        } while (localChanged);

        LLVMDisposeBuilder(builder);
        return changed;
    }
}