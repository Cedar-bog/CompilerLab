import org.bytedeco.llvm.LLVM.*;
import org.llvm4j.llvm4j.Module;

import java.util.*;

import static org.bytedeco.llvm.global.LLVM.*;

public class ConstantPropagation {
    public static boolean run(Module module) {
        LLVMModuleRef moduleRef = module.getRef();
        boolean changed = false;
        for (LLVMValueRef function = LLVMGetFirstFunction(moduleRef);
             function != null; function = LLVMGetNextFunction(function)) {
            changed |= optimizeFunction(moduleRef, function);
        }
        return changed;
    }

    private static boolean optimizeFunction(LLVMModuleRef module, LLVMValueRef function) {
        CFG cfg = buildCFG(function);

        Dataflow dataflow = new Dataflow(module, cfg);
        dataflow.run();

        return dataflow.apply();
    }

    // 控制流
    private static class CFG {
        final Map<LLVMValueRef, List<LLVMValueRef>> predecessors;
        final Map<LLVMValueRef, List<LLVMValueRef>> successors;

        CFG(Map<LLVMValueRef, List<LLVMValueRef>> predecessors,
            Map<LLVMValueRef, List<LLVMValueRef>> successors) {
            this.predecessors = predecessors;
            this.successors = successors;
        }
    }

    // 构建控制流图
    private static CFG buildCFG(LLVMValueRef function) {
        Map<LLVMValueRef, List<LLVMValueRef>> predecessors = new HashMap<>();
        Map<LLVMValueRef, List<LLVMValueRef>> successors = new HashMap<>();

        for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
             basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {

            LLVMValueRef prevInst = null;

            for (LLVMValueRef instruction = LLVMGetFirstInstruction(basicBlock);
                 instruction != null; instruction = LLVMGetNextInstruction(instruction)) {

                predecessors.computeIfAbsent(instruction, k -> new ArrayList<>());
                successors.computeIfAbsent(instruction, k -> new ArrayList<>());

                if (prevInst != null) {
                    successors.get(prevInst).add(instruction);
                    predecessors.get(instruction).add(prevInst);
                }
                prevInst = instruction;
            }

            LLVMValueRef terminator = LLVMGetBasicBlockTerminator(basicBlock);
            if (terminator != null && LLVMIsABranchInst(terminator) != null) {
                int numSuccessors = LLVMGetNumSuccessors(terminator);
                for (int i = 0; i < numSuccessors; i++) {
                    LLVMBasicBlockRef successorBasicBlock = LLVMGetSuccessor(terminator, i);
                    LLVMValueRef firstInstOfSuccessor = LLVMGetFirstInstruction(successorBasicBlock);

                    if (firstInstOfSuccessor != null) {
                        successors.get(terminator).add(firstInstOfSuccessor);
                        predecessors.computeIfAbsent(firstInstOfSuccessor, k -> new ArrayList<>());
                        predecessors.get(firstInstOfSuccessor).add(terminator);
                    }
                }
            }
        }
        return new CFG(predecessors, successors);
    }

    // 数据流值类型
    private enum Kind {
        UNDEF,
        CONST,
        NAC
    }

    // 数据流值
    private static class DataflowValue {
        private final Kind kind;
        private final int constant;

        public DataflowValue(Kind kind, int constant) {
            this.kind = kind;
            this.constant = constant;
        }

        public boolean isUndef() { return kind == Kind.UNDEF; }
        public boolean isConst() { return kind == Kind.CONST; }
        public boolean isNac()   { return kind == Kind.NAC; }

        public DataflowValue meet(DataflowValue other) {
            if (this.equals(other)) return this;
            if (this.isUndef()) return other;
            if (other.isUndef()) return this;
            return new DataflowValue(Kind.NAC, 0);
        }

        public boolean equals(DataflowValue other) {
            if (this == other) return true;
            if (kind != other.kind) return false;
            return kind != Kind.CONST || constant == other.constant;
        }
    }

    // 数据流状态
    private static class DataflowState {
        private final Map<LLVMValueRef, DataflowValue> map;

        public DataflowState() {
            this.map = new HashMap<>();
        }

        public DataflowState(DataflowState other) {
            this.map = new HashMap<>(other.map);
        }

        public DataflowValue get(LLVMValueRef variable) {
            return map.getOrDefault(variable, new DataflowValue(Kind.UNDEF, 0));
        }

        public void set(LLVMValueRef variable, DataflowValue val) {
            if (val.isUndef()) map.remove(variable);
            else map.put(variable, val);
        }

        public void meet(DataflowState other) {
            Map<LLVMValueRef, DataflowValue> result = new HashMap<>();

            for (Map.Entry<LLVMValueRef, DataflowValue> entry : this.map.entrySet()) {
                LLVMValueRef variable = entry.getKey();
                DataflowValue value1 = entry.getValue();
                DataflowValue value2 = other.get(variable);
                DataflowValue merged = value1.meet(value2);
                if (!merged.isUndef()) result.put(variable, merged);
            }

            for (Map.Entry<LLVMValueRef, DataflowValue> entry : other.map.entrySet()) {
                LLVMValueRef variable = entry.getKey();
                if (!this.map.containsKey(variable)) {
                    DataflowValue value2 = entry.getValue();
                    if (!value2.isUndef()) result.put(variable, value2);
                }
            }
            this.map.clear();
            this.map.putAll(result);
        }

        public boolean equals(DataflowState other) {
            if (this == other) return true;
            if (other == null) return false;

            for (Map.Entry<LLVMValueRef, DataflowValue> entry : this.map.entrySet()) {
                LLVMValueRef variable = entry.getKey();
                DataflowValue v1 = entry.getValue();
                DataflowValue v2 = other.get(variable);
                if (!v1.equals(v2)) return false;
            }

            for (Map.Entry<LLVMValueRef, DataflowValue> entry : other.map.entrySet()) {
                LLVMValueRef variable = entry.getKey();
                if (!this.map.containsKey(variable) && !entry.getValue().isUndef()) return false;
            }

            return true;
        }

        public DataflowState transfer(LLVMValueRef instruction) {
            DataflowState outState = new DataflowState(this);

            if (LLVMIsAAllocaInst(instruction) != null) return outState; // alloca

            if (LLVMIsALoadInst(instruction) != null) { // load
                LLVMValueRef pointer = LLVMGetOperand(instruction, 0);

                DataflowValue ptrState = this.get(pointer);

                if (ptrState.isConst()) outState.set(instruction, ptrState);
                else if (ptrState.isUndef()) outState.set(instruction, new DataflowValue(Kind.UNDEF, 0));
                else outState.set(instruction, new DataflowValue(Kind.NAC, 0));

                return outState;
            }

            if (LLVMIsAStoreInst(instruction) != null) { // store
                LLVMValueRef value = LLVMGetOperand(instruction, 0);
                LLVMValueRef pointer = LLVMGetOperand(instruction, 1);

                if (LLVMIsAGlobalVariable(pointer) != null) // 全局变量
                    outState.set(pointer, new DataflowValue(Kind.NAC, 0));
                else {
                    DataflowValue valState;
                    if (LLVMIsAConstantInt(value) != null) {
                        long longVal = LLVMConstIntGetSExtValue(value);
                        valState = new DataflowValue(Kind.CONST, (int) longVal);
                    } else valState = this.get(value);

                    outState.set(pointer, valState);
                }
                return outState;
            }

            if (LLVMIsABinaryOperator(instruction) != null
                    || LLVMIsAICmpInst(instruction) != null
                    || LLVMIsACastInst(instruction) != null) { // 运算
                boolean allConst = true;
                boolean hasNAC = false;

                for (int i = 0; i < LLVMGetNumOperands(instruction); i++) {
                    LLVMValueRef operand = LLVMGetOperand(instruction, i);
                    if (LLVMIsAConstantInt(operand) == null) {
                        DataflowValue opState = this.get(operand);
                        if (opState.isNac()) hasNAC = true;
                        else if (!opState.isConst()) allConst = false;
                    }
                }

                if (hasNAC)
                    outState.set(instruction, new DataflowValue(Kind.NAC, 0));
                else if (allConst) {
                    int result = evaluate(instruction, this);
                    outState.set(instruction, new DataflowValue(Kind.CONST, result));
                } else outState.set(instruction, new DataflowValue(Kind.UNDEF, 0));

                return outState;
            }

            return outState;
        }
    }

    // 数据流
    private static class Dataflow {
        private final Map<LLVMValueRef, DataflowState> inStates;
        private final Map<LLVMValueRef, DataflowState> outStates;
        private final Queue<LLVMValueRef> worklist;
        private final CFG cfg;
        private final DataflowState initState;

        Dataflow(LLVMModuleRef module, CFG cfg) {
            this.cfg = cfg;
            inStates = new HashMap<>();
            outStates = new HashMap<>();
            worklist = new ArrayDeque<>();

            initState = new DataflowState();
            for (LLVMValueRef global = LLVMGetFirstGlobal(module);
                 global != null; global = LLVMGetNextGlobal(global)) {

                LLVMValueRef initializer = LLVMGetInitializer(global);
                if (initializer != null && LLVMIsAConstantInt(initializer) != null) {
                    int val = (int) LLVMConstIntGetSExtValue(initializer);
                    initState.set(global, new DataflowValue(Kind.CONST, val));
                }
            }

            for (LLVMValueRef instruction : cfg.predecessors.keySet()) {
                inStates.put(instruction, new DataflowState(initState));
                outStates.put(instruction, new DataflowState(initState));
                worklist.add(instruction);
            }
        }

        public void run() {
            while (!worklist.isEmpty()) {
                LLVMValueRef instruction = worklist.poll();
                DataflowState oldOut = outStates.get(instruction);

                DataflowState newIn;
                List<LLVMValueRef> predecessors = cfg.predecessors.get(instruction);
                if (predecessors == null || predecessors.isEmpty()) newIn = new DataflowState(initState);
                else {
                    newIn = new DataflowState();
                    for (LLVMValueRef predecessor : predecessors) {
                        DataflowState predOut = outStates.get(predecessor);
                        if (predOut != null) newIn.meet(predOut);
                    }
                }

                inStates.put(instruction, newIn);

                DataflowState newOut = newIn.transfer(instruction);
                outStates.put(instruction, newOut);

                if (!newOut.equals(oldOut)) {
                    List<LLVMValueRef> successors = cfg.successors.get(instruction);
                    if (successors != null) {
                        for (LLVMValueRef successor : successors) {
                            if (!worklist.contains(successor)) worklist.add(successor);
                        }
                    }
                }
            }
        }

        public boolean apply() {
            boolean changed = false;

            for (LLVMValueRef instruction : outStates.keySet()) {
                DataflowState state = outStates.get(instruction);
                DataflowValue value = state.get(instruction);

                if (value.isConst()) {
                    LLVMTypeRef type = LLVMTypeOf(instruction);
                    LLVMValueRef constVal = LLVMConstInt(type, value.constant, 0);
                    LLVMReplaceAllUsesWith(instruction, constVal);
                    LLVMInstructionEraseFromParent(instruction);
                    changed = true;
                }
            }
            return changed;
        }

    }

    // 计算
    private static int evaluate(LLVMValueRef instruction, DataflowState state) {
        int opcode = LLVMGetInstructionOpcode(instruction);
        switch (opcode) {
            case LLVMAdd: {
                int l = getOperandConstValue(instruction, 0, state);
                int r = getOperandConstValue(instruction, 1, state);
                return l + r;
            }
            case LLVMSub: {
                int l = getOperandConstValue(instruction, 0, state);
                int r = getOperandConstValue(instruction, 1, state);
                return l - r;
            }
            case LLVMMul: {
                int l = getOperandConstValue(instruction, 0, state);
                int r = getOperandConstValue(instruction, 1, state);
                return l * r;
            }
            case LLVMSDiv: {
                int l = getOperandConstValue(instruction, 0, state);
                int r = getOperandConstValue(instruction, 1, state);
                return r == 0 ? 0 : l / r;
            }
            case LLVMSRem: {
                int l = getOperandConstValue(instruction, 0, state);
                int r = getOperandConstValue(instruction, 1, state);
                return r == 0 ? 0 : l % r;
            }
            case LLVMICmp: {
                int predicate = LLVMGetICmpPredicate(instruction);
                int l = getOperandConstValue(instruction, 0, state);
                int r = getOperandConstValue(instruction, 1, state);
                boolean result = true;
                switch (predicate) {
                    case LLVMIntEQ:  result = (l == r); break;
                    case LLVMIntNE:  result = (l != r); break;
                    case LLVMIntSLT: result = (l < r);  break;
                    case LLVMIntSGT: result = (l > r);  break;
                    case LLVMIntSLE: result = (l <= r); break;
                    case LLVMIntSGE: result = (l >= r); break;
                }
                return result ? 1 : 0;
            }
            case LLVMZExt:
                return getOperandConstValue(instruction, 0, state);
        }
        return 0;
    }

    private static int getOperandConstValue(LLVMValueRef instruction, int index, DataflowState state) {
        LLVMValueRef operand = LLVMGetOperand(instruction, index);
        if (LLVMIsAConstantInt(operand) != null)
            return (int) LLVMConstIntGetSExtValue(operand);
        else {
            DataflowValue val = state.get(operand);
            return val.constant;
        }
    }

}
